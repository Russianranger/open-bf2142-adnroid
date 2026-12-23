// OpenBF2142 for Android: the native side of GameActivity. Linked into libmain.so with the engine
// (BF2142_ANDROID_SOURCES). SDL's Java activity loads libmain.so and calls SDL_main, which runs the
// engine's main (src/Main/main.cpp, compiled as bf2142_main) with the command line the launcher made.
#include <jni.h>
#include <SDL3/SDL.h>
#include <SDL3/SDL_main.h>
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <unwind.h>

#include <atomic>
#include <string>
#include <thread>

#include <sys/syscall.h>

int bf2142_main(int argc, char** argv);
extern "C" unsigned bf2142AndroidHeartbeats(); // frames gone by (engine: Main/AndroidState.cpp)

namespace {

// The engine's stdout/stderr (its whole diagnostic log) go to a file the player can send; on Android they
// would otherwise be lost. The previous run's log is kept beside it as .prev.log.
void openLog(const std::string& path)
{
    rename(path.c_str(), (path.substr(0, path.size() - 4) + ".prev.log").c_str());
    const int fd = open(path.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) return;
    dup2(fd, 1);
    dup2(fd, 2);
    close(fd);
    setvbuf(stdout, nullptr, _IOLBF, 0);
    setvbuf(stderr, nullptr, _IONBF, 0);
}

struct Frames {
    int depth;
};

_Unwind_Reason_Code frame(struct _Unwind_Context* context, void* arg)
{
    Frames* f = static_cast<Frames*>(arg);
    const uintptr_t pc = _Unwind_GetIP(context);
    if (!pc) return _URC_END_OF_STACK;
    Dl_info info {};
    if (dladdr(reinterpret_cast<void*>(pc), &info) && info.dli_fname) {
        const char* lib = strrchr(info.dli_fname, '/');
        dprintf(2, "  #%02d pc %p %s+0x%lx %s\n", f->depth, reinterpret_cast<void*>(pc), lib ? lib + 1 : info.dli_fname,
            static_cast<unsigned long>(pc - reinterpret_cast<uintptr_t>(info.dli_fbase)), info.dli_sname ? info.dli_sname : "");
    } else {
        dprintf(2, "  #%02d pc %p\n", f->depth, reinterpret_cast<void*>(pc));
    }
    return ++f->depth < 48 ? _URC_NO_REASON : _URC_END_OF_STACK;
}

// A crash prints its stack to the log (library + offset, symbolised against out/android/symbols).
void crashed(int sig, siginfo_t* info, void*)
{
    dprintf(2, "\n[crash] signal %d (%s), fault address %p\n", sig, strsignal(sig), info ? info->si_addr : nullptr);
    Frames f {0};
    _Unwind_Backtrace(frame, &f);
    signal(sig, SIG_DFL);
    raise(sig);
}

void crashReports()
{
    struct sigaction action {};
    action.sa_sigaction = crashed;
    action.sa_flags = SA_SIGINFO | SA_ONSTACK;
    static char altStack[64 * 1024];
    stack_t ss {};
    ss.ss_sp = altStack;
    ss.ss_size = sizeof altStack;
    sigaltstack(&ss, nullptr);
    for (int sig : {SIGSEGV, SIGBUS, SIGILL, SIGFPE, SIGABRT}) sigaction(sig, &action, nullptr);
}

// --- the watchdog: when no frame (menu, loading screen or game) has gone by for a while, the log gets the game
// thread's stack and the memory, so a phone that stops loading or playing says where (there is no adb).
std::atomic<bool> g_visible {true};
pid_t g_gameThread = 0;

long kilobytes(const char* file, const char* key)
{
    FILE* f = fopen(file, "r");
    if (!f) return -1;
    char line[256];
    long value = -1;
    while (fgets(line, sizeof line, f)) {
        if (strncmp(line, key, strlen(key)) == 0) {
            value = strtol(line + strlen(key), nullptr, 10);
            break;
        }
    }
    fclose(f);
    return value;
}

void stackRequested(int, siginfo_t*, void*)
{
    dprintf(2, "[watchdog] the game thread is at:\n");
    Frames f {0};
    _Unwind_Backtrace(frame, &f);
}

void watchdog()
{
    struct sigaction action {};
    action.sa_sigaction = stackRequested;
    action.sa_flags = SA_SIGINFO | SA_ONSTACK | SA_RESTART;
    sigaction(SIGUSR2, &action, nullptr);
    unsigned last = bf2142AndroidHeartbeats();
    int still = 0, reported = 0;
    for (;;) {
        sleep(1);
        const unsigned now = bf2142AndroidHeartbeats();
        if (now != last || !g_visible.load()) {
            if (reported) dprintf(2, "[watchdog] frames again after %d s\n", still);
            last = now;
            still = reported = 0;
            continue;
        }
        ++still;
        if (still == 15 || (still > 15 && still % 30 == 0)) {
            ++reported;
            dprintf(2, "\n[watchdog] no frame for %d s; game memory %ld MB, phone memory free %ld MB\n", still,
                kilobytes("/proc/self/status", "VmRSS:") / 1024, kilobytes("/proc/meminfo", "MemAvailable:") / 1024);
            if (g_gameThread) syscall(SYS_tgkill, getpid(), g_gameThread, SIGUSR2);
        }
    }
}

std::string jstr(JNIEnv* env, jstring s)
{
    if (!s) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

} // namespace

extern "C" {

// The log file opens, crashes are reported, and the working directory becomes the engine's folder
// (symbols/, the console tables the engine reads at start).
JNIEXPORT jboolean JNICALL Java_io_github_sami16kazah_openbf2142_GameActivity_nativeSetup(JNIEnv* env, jclass, jstring workDir,
    jstring log)
{
    openLog(jstr(env, log));
    crashReports();
    const std::string dir = jstr(env, workDir);
    const bool ok = chdir(dir.c_str()) == 0;
    fprintf(stderr, "[android] engine folder %s: %s\n", dir.c_str(), ok ? "ok" : strerror(errno));
    return ok ? JNI_TRUE : JNI_FALSE;
}

// A line from the Java side in the log (the build, the phone, how the previous run ended).
JNIEXPORT void JNICALL Java_io_github_sami16kazah_openbf2142_GameActivity_nativeLog(JNIEnv* env, jclass, jstring line)
{
    fprintf(stderr, "%s\n", jstr(env, line).c_str());
}

// 1 while playing: the game holds the mouse (relative mode), or a comm rose is open (the game lets the mouse go
// to point at its entries, and the touch controls steer it from the SPOT or ORDERS finger as in play); 0 in
// menus and on the HUD's screens.
extern "C" int bf2142AndroidRoseOpen();
extern "C" int bf2142AndroidInRound();
JNIEXPORT jint JNICALL Java_io_github_sami16kazah_openbf2142_GameActivity_nativeInGame(JNIEnv*, jclass)
{
    SDL_Window* window = SDL_GetKeyboardFocus();
    if (!window) window = SDL_GetMouseFocus();
    // also in a round with the pointer up (the spawn screen after a death, maps): the published HUD mode tells
    // the touch controls which screen, and with none they stay in play (SPAWN while dead)
    return (window && SDL_GetWindowRelativeMouseMode(window)) || bf2142AndroidRoseOpen() || bf2142AndroidInRound() ? 1 : 0;
}

// The game is on screen (the watchdog stays quiet while it is not: SDL holds the game thread then).
JNIEXPORT void JNICALL Java_io_github_sami16kazah_openbf2142_GameActivity_nativeVisible(JNIEnv*, jclass, jboolean visible)
{
    g_visible.store(visible == JNI_TRUE);
}

// Whether the game takes typing now (a menu, the chat line): the Android keyboard KEYS opened closes when it
// stops (SDL leaves it up: SDL_HINT_ENABLE_SCREEN_KEYBOARD is 0).
JNIEXPORT jboolean JNICALL Java_io_github_sami16kazah_openbf2142_GameActivity_nativeTextInput(JNIEnv*, jclass)
{
    SDL_Window* window = SDL_GetKeyboardFocus();
    return window && SDL_TextInputActive(window) ? JNI_TRUE : JNI_FALSE;
}

// The local player's situation for the touch controls (engine side: Main/AndroidState.cpp).
void bf2142AndroidPlayerStates(int* out, int count);
JNIEXPORT void JNICALL Java_io_github_sami16kazah_openbf2142_GameActivity_nativePlayerStates(JNIEnv* env, jclass, jintArray out)
{
    if (!out) return;
    const jsize n = env->GetArrayLength(out);
    int values[8] = {};
    bf2142AndroidPlayerStates(values, n < 8 ? n : 8);
    env->SetIntArrayRegion(out, 0, n < 8 ? n : 8, values);
}

// A gamepad's left stick, -1..1 forward and right (FpsPad.java): the engine takes it beside W/A/S/D.
void bf2142AndroidPadStick(float forward, float right);
JNIEXPORT void JNICALL Java_io_github_sami16kazah_openbf2142_GameActivity_nativePadStick(JNIEnv*, jclass, jfloat forward,
    jfloat right)
{
    bf2142AndroidPadStick(forward, right);
}

} // extern "C"

// SDL_main: the engine's main with the launcher's command line (SDLActivity.getArguments).
int SDL_main(int argc, char* argv[])
{
    fprintf(stderr, "[android] starting:");
    for (int i = 0; i < argc; ++i) fprintf(stderr, " %s", argv[i]);
    fprintf(stderr, "\n");
    // The engine starts SDL's text input whenever a menu is up (Viewer.cpp), which on a phone would put the
    // Android keyboard over every menu: the keyboard opens only from the touch controls' KEYS.
    SDL_SetHint(SDL_HINT_ENABLE_SCREEN_KEYBOARD, "0");
    g_gameThread = static_cast<pid_t>(syscall(SYS_gettid));
    std::thread(watchdog).detach();
    const int result = bf2142_main(argc, argv);
    fprintf(stderr, "[android] the game ended (%d)\n", result);
    fflush(stdout);
    if (result == 75) {
        // the menu switched mods (Mod.activateMod): the launcher starts the game again with the new .mod
        JNIEnv* env = static_cast<JNIEnv*>(SDL_GetAndroidJNIEnv());
        jclass activity = env ? env->FindClass("io/github/sami16kazah/openbf2142/GameActivity") : nullptr;
        jmethodID relaunch = activity ? env->GetStaticMethodID(activity, "relaunch", "()V") : nullptr;
        if (relaunch) {
            env->CallStaticVoidMethod(activity, relaunch);
            fprintf(stderr, "[android] starting again with the mod the menu chose\n");
        }
        if (env && env->ExceptionCheck()) env->ExceptionClear();
    }
    // The engine's statics are not made for a second run in the same process: end it, the launcher stays.
    _exit(result);
}
