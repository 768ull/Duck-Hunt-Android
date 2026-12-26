#!/usr/bin/env python3
"""Patch only the Android host boundary; preserve upstream game/runtime logic."""
from pathlib import Path
import argparse

D = "$"

def replace_once(path: Path, old: str, new: str) -> None:
    text = path.read_text(encoding="utf-8")
    count = text.count(old)
    if count != 1:
        raise SystemExit(f"Expected exactly one anchor in {path}; found {count}: {old[:100]!r}")
    path.write_text(text.replace(old, new, 1), encoding="utf-8", newline="\n")

def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--game-root", required=True, type=Path)
    parser.add_argument("--engine-root", required=True, type=Path)
    args = parser.parse_args()

    project = args.engine_root / "runner/cyc/project.cmake"
    replace_once(
        project,
        "    add_executable(" + D + "{target} " + D + "{NESRECOMP_CYC_SOURCES} " + D + "{_nes_program_sources})",
        """    if(ANDROID)
        add_library(""" + D + """{target} SHARED """ + D + """{NESRECOMP_CYC_SOURCES} """ + D + """{_nes_program_sources})
        set_target_properties(""" + D + """{target} PROPERTIES OUTPUT_NAME "main")
    else()
        add_executable(""" + D + """{target} """ + D + """{NESRECOMP_CYC_SOURCES} """ + D + """{_nes_program_sources})
    endif()"""
    )

    cyc = args.engine_root / "runner/cyc/cyc.cmake"
    replace_once(
        cyc,
        "    find_package(SDL2 CONFIG QUIET)\n",
        """    if(ANDROID)
        if(TARGET SDL2::SDL2)
            set(SDL2_FOUND TRUE)
        endif()
    else()
        find_package(SDL2 CONFIG QUIET)
    endif()
"""
    )
    replace_once(
        cyc,
        "    target_link_libraries(" + D + "{target} PRIVATE SDL2::SDL2)\n",
        """    target_link_libraries(""" + D + """{target} PRIVATE SDL2::SDL2)
    if(ANDROID AND TARGET SDL2::SDL2main)
        target_link_libraries(""" + D + """{target} PRIVATE SDL2::SDL2main)
    endif()
"""
    )

    host = args.engine_root / "runner/cyc/cyc_host.c"
    replace_once(
        host,
        "#ifndef CYC_ORACLE\nint main(int argc, char **argv)\n{\n#ifdef CYC_STARTUP_DIAGNOSTICS",
        """#ifndef CYC_ORACLE
#if defined(__ANDROID__)
int SDL_main(int argc, char **argv)
#else
int main(int argc, char **argv)
#endif
{
#ifdef CYC_STARTUP_DIAGNOSTICS"""
    )

    # Older Android NDK sysroots expose zlib inflate/uncompress but not
    # uncompress2 (which reports exact input consumption). Keep the upstream
    # state-store logic and add a narrow Android-only compatibility wrapper.
    slot_store = args.engine_root / "external/shared-cores/recomp-persistence-core/src/slot_store.cpp"
    replace_once(
        slot_store,
        "#include <zlib.h>\n",
        """#include <zlib.h>
#if defined(__ANDROID__)
static int duckhunt_android_uncompress2(Bytef *dest, uLongf *dest_len,
                                        const Bytef *source, uLong *source_len) {
    if (!dest_len || !source_len ||
        *dest_len > (uLongf)std::numeric_limits<uInt>::max() ||
        *source_len > (uLong)std::numeric_limits<uInt>::max()) return Z_BUF_ERROR;
    z_stream stream{};
    stream.next_in = const_cast<Bytef *>(source);
    stream.avail_in = (uInt)*source_len;
    stream.next_out = dest;
    stream.avail_out = (uInt)*dest_len;
    int result = inflateInit(&stream);
    if (result != Z_OK) return result;
    result = inflate(&stream, Z_FINISH);
    if (result == Z_STREAM_END) {
        *dest_len = (uLongf)stream.total_out;
        *source_len = (uLong)stream.total_in;
        result = Z_OK;
    } else if (result == Z_OK) {
        result = Z_BUF_ERROR;
    }
    inflateEnd(&stream);
    return result;
}
#define uncompress2 duckhunt_android_uncompress2
#endif
"""
    )

    # Android NDK libc++ cannot construct filesystem::path directly from
    # std::u8string (char8_t). Paths are UTF-8 on Android's POSIX filesystem;
    # bridge through std::string only for Android, preserving upstream elsewhere.
    diagnostics = args.engine_root / "external/shared-cores/recomp-diagnostics-core/src/session_c.cpp"
    replace_once(
        diagnostics,
        "  return fs::path(u);",
        """#if defined(__ANDROID__)
  return fs::path(std::string(reinterpret_cast<const char *>(u.data()), u.size()));
#else
  return fs::path(u);
#endif"""
    )

    sdl = args.engine_root / "runner/cyc/cyc_sdl.c"
    replace_once(
        sdl,
        "    SDL_SetMainReady();\n",
        """    SDL_SetMainReady();
#if defined(__ANDROID__)
    SDL_SetHint(SDL_HINT_TOUCH_MOUSE_EVENTS, "1");
#endif
"""
    )
    replace_once(
        sdl,
        "    bool aiming = s_set.zapper_mouse && (SDL_GetWindowFlags(s_win) & SDL_WINDOW_MOUSE_FOCUS);",
        """#if defined(__ANDROID__)
    /* The Android touchscreen has no desktop mouse-focus transition. */
    bool aiming = s_set.zapper_mouse;
#else
    bool aiming = s_set.zapper_mouse && (SDL_GetWindowFlags(s_win) & SDL_WINDOW_MOUSE_FOCUS);
#endif"""
    )
    print("Applied Android SDLActivity, SDL_main and original Zapper touch adaptations.")

if __name__ == "__main__":
    main()
