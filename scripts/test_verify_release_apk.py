import io
import struct
import unittest
import zipfile

from verify_release_apk import ABIS, verify_apk, verify_elf


def elf(abi, alignment=None, machine=None):
    elf_class, expected_machine, minimum = ABIS[abi]
    data = bytearray(128)
    data[:6] = b"\x7fELF" + bytes((elf_class, 1))
    struct.pack_into("<H", data, 18, expected_machine if machine is None else machine)
    if elf_class == 2:
        struct.pack_into("<Q", data, 32, 64)
        struct.pack_into("<HH", data, 54, 56, 1)
        struct.pack_into("<I", data, 64, 1)
        struct.pack_into("<Q", data, 112, minimum if alignment is None else alignment)
    else:
        struct.pack_into("<I", data, 28, 64)
        struct.pack_into("<HH", data, 42, 32, 1)
        struct.pack_into("<I", data, 64, 1)
        struct.pack_into("<I", data, 92, minimum if alignment is None else alignment)
    return data


def apk(abi, compressed=False, wrong_abi=False, missing_dex=False):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as z:
        z.writestr("AndroidManifest.xml", b"test")
        if not missing_dex:
            z.writestr("classes.dex", b"test")
        z.writestr(f"lib/{abi}/libxul.so", elf(abi),
                   compress_type=zipfile.ZIP_DEFLATED if compressed else zipfile.ZIP_STORED)
        if wrong_abi:
            z.writestr("lib/unknown/libxul.so", b"wrong")
    return output


class NativePackageTests(unittest.TestCase):
    def test_correct_all_supported_abis(self):
        for abi in ABIS:
            with self.subTest(abi=abi):
                verify_apk(apk(abi), abi)

    def test_rejects_4kb_on_64bit(self):
        for abi in ("arm64-v8a", "x86_64"):
            with self.assertRaisesRegex(ValueError, "alignment"):
                verify_elf(elf(abi, alignment=4096), abi, abi)

    def test_rejects_wrong_machine(self):
        with self.assertRaisesRegex(ValueError, "machine"):
            verify_elf(elf("arm64-v8a", machine=62), "arm64-v8a", "bad.so")

    def test_rejects_compressed_native_library(self):
        with self.assertRaisesRegex(ValueError, "uncompressed"):
            verify_apk(apk("arm64-v8a", compressed=True), "arm64-v8a")

    def test_rejects_extra_abi(self):
        with self.assertRaisesRegex(ValueError, "Unexpected ABI"):
            verify_apk(apk("arm64-v8a", wrong_abi=True), "arm64-v8a")

    def test_rejects_incomplete_split(self):
        with self.assertRaisesRegex(ValueError, "standalone APK"):
            verify_apk(apk("arm64-v8a", missing_dex=True), "arm64-v8a")


if __name__ == "__main__":
    unittest.main()
