import json
import re
from pathlib import Path

MANIFEST = Path(__file__).resolve().parents[2] / "releases" / "lurg-notes-wear-update.json"
COMMON_SIGNER = "053fe44fabe00e67309a277918606968f6225cf1c5a1eac31448f8c620b373c0"


def test_wear_update_manifest_uses_shared_release_signer():
    manifest = json.loads(MANIFEST.read_text(encoding="utf-8"))
    assert manifest["platform"] == "android"
    assert manifest["package_name"] == "pro.lurg.notes"
    assert manifest["version_code"] == 9
    assert manifest["version_name"] == "1.2.6"
    assert manifest["signing_certificate_sha256"] == COMMON_SIGNER
    assert re.fullmatch(r"[a-f0-9]{64}", manifest["sha256"])
    assert manifest["apk_url"] == (
        "https://notes.lurg.pro/download/"
        f"lurg-notes-wear-{manifest['version_code']}-{manifest['sha256']}.apk"
    )
