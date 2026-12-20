// Host regression for Android JNI attachment ownership across SDL joystick polls.
#include <assert.h>
#include <stdarg.h>
#include <stdbool.h>
#include <stdio.h>
#include <string.h>
#include "utils.h"
#include "jvm_hooks/java_exec_hooks.c"

static struct pojav_environ_s state;
struct pojav_environ_s *pojav_environ = &state;
static JNIEnv android;
static bool attached, fail_attach, fail_callback, exception;
static int attaches, detaches, calls, refs;
static char copied[256];
static const char path[] = "file:///storage/emulated/0/Minecraft%20Test/backups/";
static const char args[] = "file:///storage/emulated/0/Minecraft%20Test/backups/\0extra";
static const char paste[] = "clipboard text";

static jint get_env(JavaVM *vm, void **out, jint version) {
    *out = attached ? &android : NULL;
    return attached ? JNI_OK : JNI_EDETACHED;
}
static jint attach(JavaVM *vm, JNIEnv **out, void *options) {
    if (fail_attach) return JNI_ERR;
    // A second AttachCurrentThread on an attached thread is a no-op, not a retain.
    if (!attached) attaches++;
    attached = true;
    *out = &android;
    return JNI_OK;
}
static jint detach(JavaVM *vm) {
    assert(attached);
    detaches++;
    attached = false;
    return JNI_OK;
}
static jbyte *bytes(JNIEnv *env, jbyteArray arr, jboolean *is_copy) { return (jbyte *)arr; }
static void release(JNIEnv *env, jbyteArray arr, jbyte *data, jint mode) {
    assert(data == (jbyte *)arr);
}
static jsize length(JNIEnv *env, jarray arr) {
    // The GLFW buffer has no trailing NUL, unlike the ProcessImpl argument block.
    return arr == (jarray)args ? sizeof args : sizeof path - 1;
}
static void region(JNIEnv *env, jbyteArray arr, jsize start, jsize count, jbyte *dst) {
    assert(start == 0 && count == length(env, arr));
    memcpy(dst, arr, count);
}
static jstring make_string(JNIEnv *env, const char *s) {
    assert(attached && env == &android && strlen(s) < sizeof copied);
    refs++;
    return (jstring)strcpy(copied, s);
}
static void drop(JNIEnv *env, jobject s) {
    assert(env == &android && attached && refs > 0);
    refs--;
}
static jboolean pending(JNIEnv *env) { return env == &android && exception; }
static void clear_error(JNIEnv *env) { exception = false; }
static void describe(JNIEnv *env) {}
static jobject callback(JNIEnv *env, jclass cls, jmethodID method, ...) {
    assert(attached && env == &android && !exception);
    calls++;
    va_list ap;
    va_start(ap, method);
    int action = va_arg(ap, int);
    jstring s = va_arg(ap, jstring);
    va_end(ap);
    if (fail_callback) {
        exception = true;
        return NULL;
    }
    if (action == CLIPBOARD_PASTE) {
        assert(!s);
        refs++;
        return (jobject)paste;
    }
    assert(action == CLIPBOARD_OPEN || action == CLIPBOARD_COPY);
    assert(!strcmp((const char *)s, path));
    return NULL;
}
jstring convertStringJVM(JNIEnv *from, JNIEnv *to, jstring s) {
    assert(from == &android && to != &android && !exception);
    return s;
}
static jint passthrough(JNIEnv *env, jobject process, jint mode, jbyteArray helperpath,
        jbyteArray prog, jbyteArray block, jint argc, jbyteArray envBlock, jint envc,
        jbyteArray dir, jintArray fds, jboolean redirect) {
    assert(!strcmp((const char *)prog, "other-xdg-open"));
    return 42;
}
static jint run(JNIEnv *env, const char *prog) {
    return hooked_ProcessImpl_forkAndExec(env, NULL, 0, NULL, (jbyteArray)prog,
            (jbyteArray)args, 2, NULL, 0, NULL, NULL, 0);
}
#define clipboard Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard

int main(void) {
    static const struct JNIInvokeInterface vm_ops = {
        .GetEnv=get_env, .AttachCurrentThread=attach, .DetachCurrentThread=detach
    };
    static JavaVM vm = &vm_ops;
    static const struct JNINativeInterface ops = {
        .GetByteArrayElements=bytes, .ReleaseByteArrayElements=release,
        .GetArrayLength=length, .GetByteArrayRegion=region,
        .NewStringUTF=make_string, .CallStaticObjectMethod=callback, .DeleteLocalRef=drop,
        .ExceptionCheck=pending, .ExceptionClear=clear_error, .ExceptionDescribe=describe
    };
    JNIEnv game = &ops;
    android = &ops;
    state.dalvikJavaVMPtr = &vm;
    state.bridgeClazz = (jclass)&state;
    state.method_accessAndroidClipboard = (jmethodID)&state;
    orig_ProcessImpl_forkAndExec = passthrough;
    attached = true;
    assert(run(&game, "other-xdg-open") == 42 && calls == 0);
    for (int i = 0; i < 1000; i++) {
        assert(run(&game, i % 2 ? "/usr/bin/xdg-open" : "xdg-open") == 0);
        // SDL's next input poll needs the exact same attachment.
        assert(attached && !detaches && !refs);
        clipboard(&game, NULL, CLIPBOARD_COPY, (jbyteArray)path);
        assert(clipboard(&game, NULL, CLIPBOARD_PASTE, NULL) == (jstring)paste);
        assert(attached && !detaches && !refs);
    }
    assert(calls == 3000);
    exception = true;
    run(&game, "xdg-open");
    assert(attached && !detaches && !refs && exception && calls == 3000);
    exception = false;
    fail_callback = true;
    run(&game, "xdg-open");
    assert(attached && !detaches && !refs && !exception && calls == 3001);
    fail_callback = false;
    attached = false;
    run(&game, "xdg-open");
    assert(!attached && attaches == 1 && detaches == 1 && !refs && calls == 3002);
    fail_attach = true;
    run(&game, "xdg-open");
    assert(!attached && detaches == 1 && calls == 3002);
    puts("PASS 1000 opens, copies and pastes, attachment ownership, exceptions and exec fallback");
}
