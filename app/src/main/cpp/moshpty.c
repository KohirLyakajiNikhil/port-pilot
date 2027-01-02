#include <jni.h>
#include <unistd.h>
#include <stdlib.h>
#include <string.h>
#include <fcntl.h>
#include <errno.h>
#include <signal.h>
#include <termios.h>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/wait.h>

/**
 * Minimal pty helper for Mosh: mosh-client is a curses application and must
 * run attached to a real terminal, so we create a pty pair, fork, wire the
 * child to the slave end and exec mosh-client. The app then reads/writes the
 * master fd and bridges it to the terminal model.
 *
 * Returns jintArray { masterFd, pid } or NULL on failure (errno via log).
 */

static void throw_errno(JNIEnv *env, const char *what) {
    jclass cls = (*env)->FindClass(env, "java/io/IOException");
    if (cls != NULL) {
        char msg[256];
        snprintf(msg, sizeof(msg), "%s failed: %s", what, strerror(errno));
        (*env)->ThrowNew(env, cls, msg);
    }
}

JNIEXPORT jintArray JNICALL
Java_com_portpilot_app_terminal_MoshPty_create(
        JNIEnv *env, jclass clazz,
        jobjectArray argv, jobjectArray envVars,
        jint rows, jint cols) {
    int master = posix_openpt(O_RDWR | O_NOCTTY);
    if (master < 0) { throw_errno(env, "posix_openpt"); return NULL; }
    if (grantpt(master) != 0) { throw_errno(env, "grantpt"); close(master); return NULL; }
    if (unlockpt(master) != 0) { throw_errno(env, "unlockpt"); close(master); return NULL; }

    char slaveName[128];
    if (ptsname_r(master, slaveName, sizeof(slaveName)) != 0) {
        throw_errno(env, "ptsname_r"); close(master); return NULL;
    }

    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = (unsigned short) rows;
    ws.ws_col = (unsigned short) cols;
    ioctl(master, TIOCSWINSZ, &ws);

    pid_t pid = fork();
    if (pid < 0) { throw_errno(env, "fork"); close(master); return NULL; }

    if (pid == 0) {
        setsid();
        int slave = open(slaveName, O_RDWR);
        if (slave < 0) _exit(126);
        ioctl(slave, TIOCSCTTY, 0);
        dup2(slave, 0);
        dup2(slave, 1);
        dup2(slave, 2);
        if (slave > 2) close(slave);
        close(master);

        if (envVars != NULL) {
            jsize n = (*env)->GetArrayLength(env, envVars);
            for (jsize i = 0; i < n; i++) {
                jstring s = (jstring) (*env)->GetObjectArrayElement(env, envVars, i);
                if (s == NULL) continue;
                const char *c = (*env)->GetStringUTFChars(env, s, NULL);
                if (c != NULL) {
                    // putenv keeps the pointer; copy it
                    char *copy = strdup(c);
                    putenv(copy);
                    (*env)->ReleaseStringUTFChars(env, s, c);
                }
            }
        }

        jsize argc = (*env)->GetArrayLength(env, argv);
        char **argv2 = (char **) malloc(sizeof(char *) * (argc + 1));
        for (jsize i = 0; i < argc; i++) {
            jstring s = (jstring) (*env)->GetObjectArrayElement(env, argv, i);
            const char *c = (*env)->GetStringUTFChars(env, s, NULL);
            argv2[i] = strdup(c ? c : "");
            if (c != NULL) (*env)->ReleaseStringUTFChars(env, s, c);
        }
        argv2[argc] = NULL;
        execv(argv2[0], argv2);
        _exit(127);
    }

    jintArray result = (*env)->NewIntArray(env, 2);
    if (result == NULL) { close(master); return NULL; }
    jint vals[2] = { (jint) master, (jint) pid };
    (*env)->SetIntArrayRegion(env, result, 0, 2, vals);
    return result;
}

JNIEXPORT void JNICALL
Java_com_portpilot_app_terminal_MoshPty_resize(
        JNIEnv *env, jclass clazz, jint fd, jint rows, jint cols, jint pid) {
    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_row = (unsigned short) rows;
    ws.ws_col = (unsigned short) cols;
    ioctl(fd, TIOCSWINSZ, &ws);
    if (pid > 0) kill((pid_t) pid, SIGWINCH);
}

JNIEXPORT void JNICALL
Java_com_portpilot_app_terminal_MoshPty_killChild(
        JNIEnv *env, jclass clazz, jint pid) {
    if (pid > 0) kill((pid_t) pid, SIGKILL);
}
