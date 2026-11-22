/*
 * wallpaper_anim.exe — live wallpaper frames for Wine's explorer desktop.
 *
 * Wine's explorer reloads the wallpaper on WM_SETTINGCHANGE but never invalidates the
 * desktop, so without a poke only the frame painted at startup is ever visible. A wine
 * process started later also lands on the default desktop, not on the session's
 * "explorer /desktop=shell" desktop - both are fixed here.
 *
 * The frames are written by the app at exactly the desktop resolution. That matters:
 * user32's PaintDesktop only clears the window with the background brush when the
 * wallpaper bitmap is SMALLER than the desktop, then draws it centred. A smaller frame
 * therefore produced a full-screen black clear on every frame (the flicker); an exact
 * size frame is a single full-window BitBlt with no erase.
 *
 * Build: x86_64-w64-mingw32-gcc -O2 -mwindows -o app/src/main/assets/wallpaper_anim.exe \
 *        tools/wallpaper_anim/wallpaper_anim.c -luser32
 */
#include <windows.h>
#include <stdio.h>
#include <stdarg.h>
#include <string.h>

static char g_dir[MAX_PATH];

static void log_line(const char *fmt, ...)
{
    char path[MAX_PATH];
    char line[512];
    va_list ap;
    FILE *f;
    if (!g_dir[0]) return;
    snprintf(path, sizeof(path), "%s\\wallpaper_anim.log", g_dir);
    f = fopen(path, "a");
    if (!f) return;
    va_start(ap, fmt);
    vsnprintf(line, sizeof(line), fmt, ap);
    va_end(ap);
    fputs(line, f);
    fputc('\n', f);
    fclose(f);
}

static void trim(char *s)
{
    char *p = s;
    size_t n;
    while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n' || *p == '"') p++;
    if (p != s) memmove(s, p, strlen(p) + 1);
    n = strlen(s);
    while (n && (s[n-1] == ' ' || s[n-1] == '\t' || s[n-1] == '\r' || s[n-1] == '\n' || s[n-1] == '"')) s[--n] = 0;
}

/* Winlator starts the session as "explorer /desktop=shell,<size>". A wine process started
 * later (this helper) lands on the default desktop instead, where the shell desktop window
 * does not exist - poking GetDesktopWindow() there never painted a frame. */
static void enter_session_desktop(void)
{
    HDESK desk = NULL;
    int attempt;
    /* A process may set its thread desktop only before it owns any window. The shell desktop
     * may still be initialising when this helper starts, so retry briefly. */
    for (attempt = 0; attempt < 10; attempt++) {
        desk = OpenDesktopA("shell", 0, FALSE, 0x01FF /* DESKTOP_ALL_ACCESS */);
        if (desk) break;
        Sleep(300);
    }
    if (desk) {
        if (SetThreadDesktop(desk)) log_line("attached to shell desktop");
        else log_line("SetThreadDesktop failed err=%lu", GetLastError());
    } else {
        log_line("OpenDesktop(shell) failed err=%lu", GetLastError());
    }
}

/* One reload + one repaint. SPIF_UPDATEINIFILE is required because explorer reloads the
 * wallpaper with pvParam = NULL, i.e. the path stored in Control Panel\Desktop\Wallpaper. */
static void apply_frame(const char *path)
{
    HWND hwnd = GetDesktopWindow();
    SystemParametersInfoA(SPI_SETDESKWALLPAPER, 0, (PVOID)path,
                          SPIF_UPDATEINIFILE | SPIF_SENDCHANGE);
    if (!hwnd) return;
    SendMessageA(hwnd, WM_SETTINGCHANGE, SPI_SETDESKWALLPAPER, 0);
    RedrawWindow(hwnd, NULL, NULL,
                 RDW_INVALIDATE | RDW_ERASE | RDW_UPDATENOW | RDW_ALLCHILDREN);
}

int WINAPI WinMain(HINSTANCE instance, HINSTANCE prev, LPSTR cmdline, int show)
{
    char manifest[MAX_PATH] = {0};
    char current[8] = {0};
    char *slash;
    int idle = 0;
    int applied = 0;

    (void)instance; (void)prev; (void)show;
    if (!cmdline || !*cmdline) return 1;
    strncpy(manifest, cmdline, sizeof(manifest) - 1);
    trim(manifest);
    if (!*manifest) return 1;

    strncpy(g_dir, manifest, sizeof(g_dir) - 1);
    slash = strrchr(g_dir, '\\');
    if (!slash) slash = strrchr(g_dir, '/');
    if (slash) *slash = 0;

    log_line("start manifest=%s dir=%s", manifest, g_dir);

    enter_session_desktop();
    log_line("desktop hwnd=%p", (void *)GetDesktopWindow());

    for (;;) {
        FILE *f = fopen(manifest, "r");
        if (!f) {
            if (++idle > 1200) { log_line("manifest gone; exit"); break; }
            Sleep(30);
            continue;
        }
        idle = 0;
        char line[32] = {0};
        if (fgets(line, sizeof(line), f)) trim(line);
        fclose(f);

        if (strcmp(line, "QUIT") == 0) { log_line("quit"); break; }
        if (line[0] && strcmp(line, current) != 0) {
            char path[MAX_PATH];
            const char *which = (line[0] == 'B' || line[0] == 'b') ? "b" : "a";
            strcpy(current, line);
            snprintf(path, sizeof(path), "%s\\wallpaper_%s.bmp", g_dir, which);
            if (GetFileAttributesA(path) != INVALID_FILE_ATTRIBUTES) {
                apply_frame(path);
                if (applied < 20 || (applied % 100) == 0)
                    log_line("frame %s applied=%d", which, applied);
                applied++;
            } else {
                log_line("missing bitmap %s", path);
            }
        }
        Sleep(30);
    }
    return 0;
}
