#!/usr/bin/env python3
"""Fail-closed checks for the native payload of a standalone AZ Browser APK."""
import argparse
import struct
import zipfile

ABIS = {
    "arm64-v8a": (2, 183, 16384),
    "armeabi-v7a": (1, 40, 4096),
    "x86_64": (2, 62, 16384),
}


def verify_elf(data, abi, name):
    elf_class, machine, page_size = ABIS[abi]
    if len(data) < 64 or data[:4] != b"\x7fELF" or data[4] != elf_class or data[5] != 1:
        raise ValueError(f"{name}: invalid ELF type for {abi}")
    if struct.unpack_from("<H", data, 18)[0] != machine:
        raise ValueError(f"{name}: incorrect ELF machine for {abi}")

    if elf_class == 2:
        off = struct.unpack_from("<Q", data, 32)[0]
        size, count = struct.unpack_from("<HH", data, 54)
        minimum = 56
    else:
        off = struct.unpack_from("<I", data, 28)[0]
        size, count = struct.unpack_from("<HH", data, 42)
        minimum = 32
    if count == 0 or size < minimum or off + count * size > len(data):
        raise ValueError(f"{name}: invalid program header table")

    loads = 0
    for i in range(count):
        ph = off + i * size
        if struct.unpack_from("<I", data, ph)[0] != 1:
            continue
        loads += 1
        if elf_class == 2:
            offset, vaddr = struct.unpack_from("<QQ", data, ph + 8)
            alignment = struct.unpack_from("<Q", data, ph + 48)[0]
        else:
            offset, vaddr = struct.unpack_from("<II", data, ph + 4)
            alignment = struct.unpack_from("<I", data, ph + 28)[0]
        if alignment < page_size or alignment & (alignment - 1) or offset % page_size != vaddr % page_size:
            raise ValueError(f"{name}: incompatible PT_LOAD alignment {alignment}")
    if not loads:
        raise ValueError(f"{name}: no loadable segment")


def verify_apk(filename, abi):
    with zipfile.ZipFile(filename) as apk:
        invalid = apk.testzip()
        if invalid:
            raise ValueError(f"CRC verification failed: {invalid}")
        names = apk.namelist()
        if len(names) != len(set(names)):
            raise ValueError("Duplicate APK ZIP entries")
        for required in ("AndroidManifest.xml", "classes.dex", f"lib/{abi}/libxul.so"):
            if required not in names:
                raise ValueError(f"Missing standalone APK member: {required}")
        libs = [m for m in apk.infolist() if m.filename.startswith("lib/") and m.filename.endswith(".so")]
        for member in libs:
            if not member.filename.startswith(f"lib/{abi}/"):
                raise ValueError(f"Unexpected ABI payload: {member.filename}")
            if member.compress_type != zipfile.ZIP_STORED:
                raise ValueError(f"Native library must be uncompressed: {member.filename}")
            verify_elf(apk.read(member), abi, member.filename)
        print(f"{filename}: ZIP integrity and {len(libs)} {abi} ELF libraries verified")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk")
    parser.add_argument("abi", choices=ABIS)
    args = parser.parse_args()
    verify_apk(args.apk, args.abi)
