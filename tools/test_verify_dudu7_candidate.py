import pathlib
import tempfile
import unittest
import zipfile
from verify_dudu7_candidate import verify, CERT

class CandidateGateTest(unittest.TestCase):
    def test_only_exact_package_newer_code_and_original_certificate_pass(self):
        with tempfile.TemporaryDirectory() as directory:
            apk = pathlib.Path(directory) / "Metrolist-dudu7-14.1.0.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("lib/arm64-v8a/test.so", b"a")
                archive.writestr("lib/armeabi-v7a/test.so", b"b")
            badging = "package: name='com.metrolist.music.dudu7.debug' versionCode='1370093' versionName='14.1.0'"
            signature = "Signer #1 certificate SHA-256 digest: " + CERT
            self.assertEqual(verify(apk, badging, signature, 1370092)["versionCode"], 1370093)
            self.assertEqual(verify(apk, badging, "V2 Signer: certificate SHA-256 digest: " + CERT, 1370092)["versionCode"], 1370093)
            for args in [
                (badging.replace("dudu7.debug", "dudu7.kmp.preview.debug"), signature, 1370092),
                (badging, signature, 1370093),
                (badging, signature.replace(CERT, "0" * 64), 1370092),
                (badging, signature + "\nSigner #2 certificate SHA-256 digest: " + CERT, 1370092),
            ]:
                with self.assertRaises(ValueError):
                    verify(apk, *args)
            with zipfile.ZipFile(apk, "w") as archive:
                archive.writestr("lib/arm64-v8a/test.so", b"a")
            with self.assertRaises(ValueError):
                verify(apk, badging, signature, 1370092)

if __name__ == "__main__":
    unittest.main()
