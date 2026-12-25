# Service add-ons

Service add-ons are Android APK modules with their own app/process, optional native UI and
host capabilities. Each service lives in its own directory:

```text
services/<slug>/
├── addon.json       # canonical manifest and release metadata
├── build.gradle     # Android application module
└── src/main/
    ├── AndroidManifest.xml
    ├── aidl/dev/alge/jump/addon/*.aidl
    ├── java/...
    └── res/...
```

Requirements:

- `"type": "service"` in `addon.json`.
- `applicationId` equals the add-on `id`; package name, `versionCode` and `versionName` are
  read from `addon.json` by the module's `build.gradle`.
- Copy the two Jump AIDL contracts (`IJumpAddonService.aidl` and
  `IJumpBrowserControl.aidl`) into the module. The AIDL package must remain
  `dev.alge.jump.addon`.
- The runtime service manifest is generated from `addon.json` as the raw resource
  `addon_manifest.json`; return it from `getManifest()` instead of hardcoding a second
  manifest.
- Validate the caller is `dev.alge.jump` in every AIDL method, including `getManifest()`.
- Native UI activities must require the host-issued single-use token.
- Every method keeps `stop()` complete and `getState()` cheap.
- `versionCode` increases with every published APK; published APKs are never rebuilt or
  re-signed with a different key.

Service APKs for the official repository are signed by the protected release workflow.
Contributors must not add signing keys to source. See [../docs/SIGNING.md](../docs/SIGNING.md).
The host contract, lifecycle and `browser.control` commands are documented in the
[Jump Browser add-on guide](https://github.com/algehq/jump/blob/master/ADDONS.md).
