#!/usr/bin/env python3
"""Validate and build the Jump Add-ons source repository.

The source repository is intentionally split into `extensions/` and `services/`.
Built files are never committed to `main`: they are staged for GitHub Releases and a
generated index branch.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ID_RE = re.compile(r"^[A-Za-z0-9._-]{1,128}$")
PERMISSIONS = {
    "storage",
    "ui",
    "clipboard",
    "tabs",
    "browser.control",
    "settings",
    "network",
    "page.scripts",
}
EXTENSION_PERMISSIONS = PERMISSIONS - {"page.scripts"}
SERVICE_PERMISSIONS = {"page.scripts", "browser.control", "browser.automation"}
SOURCE_URL_BASE = "https://github.com/algehq/jump-addons/tree/main"
MAX_SHARD_BYTES = 180 * 1024
MAX_SHARD_ADDONS = 100
ADDONS_PER_RELEASE_BUCKET = 50
DEFAULT_ARTIFACT_BASE_URL = "https://github.com/algehq/jump-addons/releases/download"


class BuildError(RuntimeError):
    pass


def load_json(path: Path) -> dict:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except Exception as exc:
        raise BuildError(f"{path}: invalid JSON: {exc}") from exc


def write_json(path: Path, data: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def safe_rel_path(value: str) -> bool:
    if not isinstance(value, str) or not value:
        return False
    norm = value.replace("\\", "/")
    if norm.startswith("/") or norm == ".." or norm.startswith("../") or "../" in norm:
        return False
    if re.match(r"^[A-Za-z]:", norm):
        return False
    return True


def validate_string_list(value: object, label: str, allow_empty: bool = True) -> list[str]:
    if value is None:
        return []
    if not isinstance(value, list) or any(not isinstance(v, str) or not v.strip() for v in value):
        raise BuildError(f"{label} must be an array of non-empty strings")
    out = list(dict.fromkeys(v.strip() for v in value))
    if not allow_empty and not out:
        raise BuildError(f"{label} must not be empty")
    return out


def discover_addons() -> list[dict]:
    addons: list[dict] = []
    seen_ids: set[str] = set()
    for kind, folder, expected_type in (
        ("extensions", "extensions", "extension"),
        ("services", "services", "service"),
    ):
        base = ROOT / folder
        if not base.is_dir():
            continue
        for entry in sorted(base.iterdir()):
            if not entry.is_dir() or entry.name.startswith("."):
                continue
            manifest_path = entry / "addon.json"
            if not manifest_path.is_file():
                raise BuildError(f"{entry}: missing addon.json")
            meta = load_json(manifest_path)
            addon_id = str(meta.get("id", "")).strip()
            if not ID_RE.fullmatch(addon_id):
                raise BuildError(f"{manifest_path}: invalid add-on id")
            if addon_id in seen_ids:
                raise BuildError(f"duplicate add-on id: {addon_id}")
            seen_ids.add(addon_id)

            meta_type = str(meta.get("type", "")).strip().lower()
            if meta_type != expected_type:
                raise BuildError(
                    f"{manifest_path}: type must be '{expected_type}' inside {folder}/"
                )
            if meta.get("schema", 1) != 1:
                raise BuildError(f"{manifest_path}: schema must be 1")
            version = str(meta.get("version", "")).strip()
            if not version:
                raise BuildError(f"{manifest_path}: missing version")
            version_code = meta.get("versionCode", 1)
            if not isinstance(version_code, int) or version_code < 1:
                raise BuildError(f"{manifest_path}: versionCode must be a positive integer")
            api_version = meta.get("apiVersion", 2)
            if not isinstance(api_version, int) or api_version < 1 or api_version > 2:
                raise BuildError(f"{manifest_path}: apiVersion must be between 1 and 2")

            permissions = validate_string_list(meta.get("permissions"), f"{manifest_path}: permissions")
            allowed = EXTENSION_PERMISSIONS if expected_type == "extension" else SERVICE_PERMISSIONS
            unknown = sorted(set(permissions) - allowed)
            if unknown:
                raise BuildError(f"{manifest_path}: unsupported permissions: {', '.join(unknown)}")

            name = str(meta.get("name", addon_id)).strip() or addon_id
            meta["id"] = addon_id
            meta["name"] = name
            meta["type"] = expected_type
            meta["version"] = version
            meta["versionCode"] = version_code
            meta["apiVersion"] = api_version
            meta["permissions"] = permissions
            meta["_kind"] = kind
            meta["_slug"] = entry.name
            meta["_dir"] = entry

            if expected_type == "extension":
                validate_extension(meta, manifest_path)
            else:
                validate_service(meta, manifest_path)
            addons.append(meta)
    return addons


def validate_extension(meta: dict, manifest_path: Path) -> None:
    directory: Path = meta["_dir"]
    scripts = meta.get("content_scripts", [])
    if not isinstance(scripts, list):
        raise BuildError(f"{manifest_path}: content_scripts must be an array")
    for idx, rule in enumerate(scripts):
        if not isinstance(rule, dict):
            raise BuildError(f"{manifest_path}: content_scripts[{idx}] must be an object")
        matches = validate_string_list(rule.get("matches"), f"{manifest_path}: content_scripts[{idx}].matches")
        if not matches:
            raise BuildError(f"{manifest_path}: content_scripts[{idx}] needs matches")
        js = validate_string_list(rule.get("js"), f"{manifest_path}: content_scripts[{idx}].js")
        css = validate_string_list(rule.get("css"), f"{manifest_path}: content_scripts[{idx}].css")
        if not js and not css:
            continue
        for rel in js + css:
            if not safe_rel_path(rel):
                raise BuildError(f"{manifest_path}: unsafe script path: {rel}")
            target = (directory / rel).resolve()
            try:
                target.relative_to(directory.resolve())
            except ValueError as exc:
                raise BuildError(f"{manifest_path}: script path escapes add-on directory: {rel}") from exc
            if not target.is_file():
                raise BuildError(f"{manifest_path}: referenced file not found: {rel}")


def validate_service(meta: dict, manifest_path: Path) -> None:
    directory: Path = meta["_dir"]
    if not (directory / "build.gradle").is_file():
        raise BuildError(f"{manifest_path}: service add-on needs build.gradle")
    ui_activity = str(meta.get("ui_activity", "")).strip()
    if ui_activity and not re.fullmatch(r"[A-Za-z0-9_.$]{1,200}", ui_activity):
        raise BuildError(f"{manifest_path}: invalid ui_activity")
    icon = str(meta.get("icon", "")).strip()
    if icon and not re.fullmatch(r"[A-Za-z0-9_-]{1,40}", icon):
        raise BuildError(f"{manifest_path}: invalid icon")


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def zip_extension(source_dir: Path, dest: Path) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(dest, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for file in sorted(source_dir.rglob("*")):
            if not file.is_file():
                continue
            rel = file.relative_to(source_dir)
            if any(part.startswith(".") for part in rel.parts):
                continue
            if len(rel.parts) == 1 and rel.name.lower() in {"readme.md", "changelog.md"}:
                continue
            info = zipfile.ZipInfo(rel.as_posix(), date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, file.read_bytes(), compresslevel=9)


def find_sdk_tool(name: str) -> Path | None:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        default = Path.home() / ".local/android/sdk"
        if default.is_dir():
            sdk = str(default)
        else:
            return None
    build_tools = Path(sdk) / "build-tools"
    if not build_tools.is_dir():
        return None
    versions = sorted((p for p in build_tools.iterdir() if p.is_dir()), key=lambda p: p.name, reverse=True)
    for version_dir in versions:
        candidate = version_dir / name
        if candidate.is_file():
            return candidate
    return None


def build_service(meta: dict, dest: Path) -> None:
    slug = meta["_slug"]
    service_dir = meta["_dir"]
    gradlew = ROOT / "gradlew"
    if not gradlew.is_file():
        raise BuildError("gradlew is missing; restore the Gradle wrapper")
    if not os.environ.get("ADDON_KEYSTORE_FILE"):
        raise BuildError(
            "service release builds need ADDON_KEYSTORE_FILE/ADDON_KEYSTORE_PASSWORD/"
            "ADDON_KEY_ALIAS/ADDON_KEY_PASSWORD so published APKs are signed"
        )
    cmd = [str(gradlew), "--no-daemon", f":services:{slug}:assembleRelease"]
    proc = subprocess.run(cmd, cwd=ROOT, text=True, capture_output=True)
    if proc.returncode != 0:
        sys.stderr.write(proc.stdout)
        sys.stderr.write(proc.stderr)
        raise BuildError(f"Gradle failed for service add-on {slug}")
    release_dir = service_dir / "build/outputs/apk/release"
    apks = sorted(p for p in release_dir.glob("*.apk") if "unsigned" not in p.name)
    if not apks:
        raise BuildError(f"No signed release APK produced for {slug}")
    apk = apks[0]

    aapt2 = find_sdk_tool("aapt2")
    if aapt2:
        dumped = subprocess.run([str(aapt2), "dump", "badging", str(apk)], text=True, capture_output=True)
        if dumped.returncode != 0:
            raise BuildError(f"Unable to inspect APK for {slug}: {dumped.stderr.strip()}")
        first = dumped.stdout.splitlines()[0] if dumped.stdout else ""
        pkg_match = re.search(r"name='([^']+)'", first)
        ver_match = re.search(r"versionCode='(\d+)'", first)
        if not pkg_match or pkg_match.group(1) != meta["id"]:
            raise BuildError(f"APK package does not match add-on id for {slug}")
        if not ver_match or int(ver_match.group(1)) != meta["versionCode"]:
            raise BuildError(f"APK versionCode does not match addon.json for {slug}")

    apksigner = find_sdk_tool("apksigner")
    if apksigner:
        verified = subprocess.run(
            [str(apksigner), "verify", "--print-certs", str(apk)], text=True, capture_output=True
        )
        if verified.returncode != 0:
            raise BuildError(f"APK signature check failed for {slug}: {verified.stderr.strip()}")
        if "Android Debug" in (verified.stdout + verified.stderr):
            raise BuildError(f"Refusing to publish a debug-signed service APK for {slug}")

    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(apk, dest)


def compact_addon(addon: dict) -> dict:
    latest = max(addon.get("versions", []), key=lambda v: int(v.get("versionCode", 0)))
    return {
        **{k: v for k, v in addon.items() if k != "versions"},
        "versions": [latest],
    }


def write_catalog(repo_dir: Path, catalog_addons: list[dict], schema: int) -> int:
    index_dir = repo_dir / "index"
    if index_dir.exists():
        for old in index_dir.glob("*.json"):
            old.unlink()
    index_dir.mkdir(parents=True, exist_ok=True)

    if schema == 1:
        addons = [
            compact_addon(addon)
            for addon in sorted(catalog_addons, key=lambda a: a["id"].lower())
        ]
        write_json(
            repo_dir / "repo.json",
            {
                "schema": 1,
                "name": "Jump Add-ons",
                "homepage": "https://github.com/algehq/jump-addons",
                "addons": addons,
            },
        )
        return 0

    shards: list[list[dict]] = []
    current: list[dict] = []
    current_size = 2
    for addon in sorted(catalog_addons, key=lambda a: a["id"].lower()):
        item = compact_addon(addon)
        encoded = json.dumps(item, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        item_size = len(encoded) + 1
        if current and (len(current) >= MAX_SHARD_ADDONS or current_size + item_size > MAX_SHARD_BYTES):
            shards.append(current)
            current = []
            current_size = 2
        current.append(item)
        current_size += item_size
    if current:
        shards.append(current)

    shard_urls = []
    for number, items in enumerate(shards):
        name = f"index/shard-{number:04d}.json"
        write_json(repo_dir / name, {"schema": 2, "addons": items})
        shard_urls.append(name)

    write_json(
        repo_dir / "repo.json",
        {
            "schema": 2,
            "name": "Jump Add-ons",
            "homepage": "https://github.com/algehq/jump-addons",
            "shards": shard_urls,
        },
    )
    return len(shards)


def assign_release_tags(addons: list[dict], repo_dir: Path) -> dict[str, str]:
    """Assign each add-on to a shared artifact release bucket, persistently.

    A bucket holds at most ADDONS_PER_RELEASE_BUCKET add-ons, with all of their
    versions as immutable release assets. Existing assignments recorded in
    distribution manifests never move, so published URLs stay stable.
    """
    assignments: dict[str, str] = {}
    counts: dict[str, int] = {}
    for meta in addons:
        existing = read_existing_addon(repo_dir, meta["id"])
        if existing:
            tag = str(existing.get("release_tag", "")).strip()
            if tag:
                if not re.fullmatch(r"artifacts-\d{3,}", tag):
                    raise BuildError(f"{meta['id']}: invalid release_tag in distribution manifest")
                assignments[meta["id"]] = tag
                counts[tag] = counts.get(tag, 0) + 1

    for meta in sorted(addons, key=lambda a: a["id"].lower()):
        addon_id = meta["id"]
        if addon_id in assignments:
            continue
        number = 0
        while counts.get(f"artifacts-{number:03d}", 0) >= ADDONS_PER_RELEASE_BUCKET:
            number += 1
        tag = f"artifacts-{number:03d}"
        assignments[addon_id] = tag
        counts[tag] = counts.get(tag, 0) + 1
    return assignments


def build(args: argparse.Namespace) -> int:
    addons = discover_addons()
    repo_dir = Path(args.repo_dir).resolve()
    artifacts_dir = Path(args.artifacts_dir).resolve()
    base_url = args.artifact_base_url.rstrip("/")
    if not (base_url.startswith("https://") or base_url.startswith("http://")):
        raise BuildError("--artifact-base-url must be an absolute HTTP(S) URL")

    repo_dir.mkdir(parents=True, exist_ok=True)
    if artifacts_dir.exists():
        shutil.rmtree(artifacts_dir)
    artifacts_dir.mkdir(parents=True, exist_ok=True)

    release_tags = assign_release_tags(addons, repo_dir)
    built: list[str] = []
    reused: list[str] = []
    catalog_addons: list[dict] = []

    for meta in addons:
        kind = meta["_kind"]
        slug = meta["_slug"]
        addon_id = meta["id"]
        if kind == "services" and args.skip_services:
            existing = read_existing_addon(repo_dir, addon_id)
            if existing:
                catalog_addons.append(existing)
                reused.append(addon_id)
            continue

        source = str(meta.get("source", "")).strip() or f"{SOURCE_URL_BASE}/{kind}/{slug}"
        manifest_path = repo_dir / "addons" / f"{addon_id}.json"
        existing = read_existing_addon(repo_dir, addon_id)
        release_tag = release_tags[addon_id]
        versions: list[dict] = existing.get("versions", []) if existing else []
        current = next((v for v in versions if int(v.get("versionCode", 0)) == meta["versionCode"]), None)

        if current is not None:
            if current.get("version") != meta["version"]:
                raise BuildError(
                    f"{addon_id}: versionCode {meta['versionCode']} was already published as "
                    f"{current.get('version')}; bump versionCode"
                )
            reused.append(addon_id)
        else:
            ext = "zip" if kind == "extensions" else "apk"
            filename = f"{addon_id}-{meta['versionCode']}.{ext}"
            artifact = artifacts_dir / release_tag / filename
            if kind == "extensions":
                zip_extension(meta["_dir"], artifact)
            else:
                build_service(meta, artifact)
            sha = sha256_file(artifact)
            size = artifact.stat().st_size
            current = {
                "version": meta["version"],
                "versionCode": meta["versionCode"],
                "apiVersion": meta["apiVersion"],
                "minJumpVersion": str(meta.get("minJumpVersion", "")),
                "url": f"{base_url}/{release_tag}/{filename}",
                "sha256": sha,
                "size": size,
                "permissions": list(meta["permissions"]),
                "changelog": str(meta.get("changelog", "")).strip(),
            }
            versions.append(current)
            versions.sort(key=lambda v: int(v.get("versionCode", 0)))
            built.append(addon_id)
            print(f"  built {addon_id} v{meta['version']} (vc {meta['versionCode']}): {size} bytes, sha256 {sha}")

        record = {
            "id": addon_id,
            "name": meta["name"],
            "type": meta["type"],
            "description": str(meta.get("description", "")),
            "source": source,
            "icon": str(meta.get("icon", "")),
            "permissions": list(meta["permissions"]),
            "release_tag": release_tag,
            "versions": versions,
        }
        write_json(manifest_path, record)
        catalog_addons.append(record)

    shards = write_catalog(repo_dir, catalog_addons, args.schema)
    shard_text = f", {shards} index shard(s)" if args.schema == 2 else ""
    print(
        f"Repository written to {repo_dir}: {len(catalog_addons)} add-ons{shard_text}; "
        f"{len(built)} built, {len(reused)} reused"
    )
    return 0


def read_existing_addon(repo_dir: Path, addon_id: str) -> dict | None:
    path = repo_dir / "addons" / f"{addon_id}.json"
    if not path.is_file():
        return None
    data = load_json(path)
    if not isinstance(data, dict):
        raise BuildError(f"{path}: expected an object")
    return data


def cmd_validate(_args: argparse.Namespace) -> int:
    addons = discover_addons()
    ext = sum(1 for a in addons if a["type"] == "extension")
    svc = sum(1 for a in addons if a["type"] == "service")
    print(f"Validated {len(addons)} add-on(s): {ext} extension(s), {svc} service add-on(s)")
    for a in addons:
        print(f"  {a['type']:9s} {a['id']} v{a['version']} (vc {a['versionCode']})")
    return 0


def cmd_build(args: argparse.Namespace) -> int:
    return build(args)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    validate = sub.add_parser("validate", help="validate source add-ons")
    validate.set_defaults(func=cmd_validate)
    build_parser = sub.add_parser("build", help="build changed add-ons and write a distribution tree")
    build_parser.add_argument("--repo-dir", required=True)
    build_parser.add_argument("--artifacts-dir", required=True)
    build_parser.add_argument("--artifact-base-url", default=DEFAULT_ARTIFACT_BASE_URL)
    build_parser.add_argument("--skip-services", action="store_true")
    build_parser.add_argument(
        "--schema",
        type=int,
        choices=(1, 2),
        default=1,
        help="repository schema (1 works with current Jump; 2 requires sharded-index host support)",
    )
    build_parser.set_defaults(func=cmd_build)
    args = parser.parse_args()
    try:
        return args.func(args)
    except BuildError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
