import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from build_sdl_runtime import PAGE_ALIGN, fail, git_at, run, sha256_of

ABIS = ("arm64-v8a", "armeabi-v7a")
PATCH_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "mobileglues")
SUBMODULES = [
    "MobileGlues-cpp/3rdparty/glslang",
    "MobileGlues-cpp/3rdparty/SPIRV-Cross",
    "MobileGlues-cpp/3rdparty/xxhash",
    "MobileGlues-cpp/include/ska",
]
LIBRARY = "libmobileglues.so"
ELF_CLASS = {"arm64-v8a": 2, "armeabi-v7a": 1}


def patches():
    return sorted(os.path.join(PATCH_DIR, name) for name in os.listdir(PATCH_DIR) if name.endswith(".patch"))


def recipe_key(pin):
    digest = hashlib.sha256()
    digest.update(pin["commit"].encode())
    with open(os.path.abspath(__file__), "rb") as handle:
        digest.update(handle.read())
    for path in patches():
        digest.update(os.path.basename(path).encode())
        with open(path, "rb") as handle:
            digest.update(handle.read())
    return digest.hexdigest()[:16]


def source(pin, cache):
    root = git_at(pin["repo"], pin["commit"], os.path.join(cache, "mobileglues-" + pin["commit"][:12]))
    run(["git", "-C", root, "submodule", "update", "--init", "--depth", "1", "--"] + SUBMODULES)
    return root


def patched_copy(root, work):
    target = os.path.join(work, "mobileglues")
    shutil.rmtree(target, ignore_errors=True)
    shutil.copytree(root, target, ignore=shutil.ignore_patterns(".git"))
    for path in patches():
        run(["git", "apply", path], cwd=target)
    print("правки MobileGlues применены:", len(patches()))
    return target


def check_library(path, abi):
    with open(path, "rb") as handle:
        header = handle.read(5)
    if header[:4] != b"\x7fELF" or header[4] != ELF_CLASS[abi]:
        fail("{} — не ELF под {}".format(path, abi))


def build(src, work, abi, ndk, cmake, jobs):
    build_dir = os.path.join(work, "build-" + abi)
    shutil.rmtree(build_dir, ignore_errors=True)
    run([
        cmake, "-S", os.path.join(src, "MobileGlues-cpp"), "-B", build_dir, "-G", "Ninja",
        "-DCMAKE_TOOLCHAIN_FILE=" + os.path.join(ndk, "build", "cmake", "android.toolchain.cmake"),
        "-DANDROID_ABI=" + abi,
        "-DANDROID_PLATFORM=android-26",
        "-DANDROID_STL=c++_static",
        "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
        "-DCMAKE_BUILD_TYPE=Release",
        "-DCMAKE_SHARED_LINKER_FLAGS=" + PAGE_ALIGN,
    ], log=os.path.join(work, abi + "-configure.log"))
    run([cmake, "--build", build_dir, "-j", str(jobs)], log=os.path.join(work, abi + "-build.log"))
    library = os.path.join(build_dir, LIBRARY)
    if not os.path.isfile(library):
        fail("сборка MobileGlues под {} не оставила {}".format(abi, LIBRARY))
    return library


def main():
    parser = argparse.ArgumentParser(description="Собирает libmobileglues.so из закреплённого исходника с правками scripts/mobileglues/*.patch")
    parser.add_argument("--sources", required=True)
    parser.add_argument("--ndk", default=os.environ.get("ANDROID_NDK_HOME", ""))
    parser.add_argument("--cmake", default="cmake")
    parser.add_argument("--cache", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--abi", action="append", choices=ABIS)
    parser.add_argument("--jobs", type=int, default=2)
    args = parser.parse_args()
    if not args.ndk or not os.path.isdir(args.ndk):
        fail("не найден NDK (--ndk или ANDROID_NDK_HOME)")
    strip = os.path.join(args.ndk, "toolchains", "llvm", "prebuilt", "linux-x86_64", "bin", "llvm-strip")
    if not os.path.isfile(strip):
        fail("в NDK нет " + strip)

    with open(args.sources, encoding="utf-8") as handle:
        pin = json.load(handle)["builds"]["mobileglues"]
    key = recipe_key(pin)
    done = os.path.join(args.cache, "mobileglues-built-" + key)
    abis = args.abi or list(ABIS)

    if not all(os.path.isfile(os.path.join(done, abi, LIBRARY)) for abi in abis):
        work = os.path.join(args.cache, "mobileglues-work")
        os.makedirs(work, exist_ok=True)
        src = patched_copy(source(pin, args.cache), work)
        for abi in abis:
            library = build(src, work, abi, args.ndk, args.cmake, args.jobs)
            target = os.path.join(done, abi, LIBRARY)
            os.makedirs(os.path.dirname(target), exist_ok=True)
            run([strip, "--strip-unneeded", "-o", target, library])
            check_library(target, abi)
        shutil.rmtree(work, ignore_errors=True)

    if os.path.isdir(args.out):
        shutil.rmtree(args.out)
    os.makedirs(args.out)
    built = {}
    for abi in abis:
        target = os.path.join(args.out, abi, LIBRARY)
        os.makedirs(os.path.dirname(target))
        shutil.copyfile(os.path.join(done, abi, LIBRARY), target)
        built[abi] = sha256_of(target)
    with open(os.path.join(args.out, "millida-mobileglues.json"), "w", encoding="utf-8", newline="\n") as handle:
        json.dump({"version": pin["version"], "commit": pin["commit"], "recipe": key,
                   "patches": [os.path.basename(path) for path in patches()], "sha256": built}, handle, indent=2)
        handle.write("\n")
    print("MobileGlues", pin["version"], "с правками:", ", ".join(abis))


if __name__ == "__main__":
    main()
