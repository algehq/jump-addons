# Extensions

Extension add-ons are ZIP packages: `addon.json` plus content scripts and assets. They have
no native Android code and no install prompt. Each extension lives in its own directory:

```text
extensions/<slug>/
├── addon.json       # Jump extension manifest (required, at package root)
├── content.js
├── content.css
└── assets/...
```

Requirements:

- `"type": "extension"` in `addon.json`.
- `id` matches `[A-Za-z0-9._-]{1,128}` and is unique across both extensions and services.
- `versionCode` increases with every published change.
- Every `js`/`css` path in `content_scripts` is relative, stays inside the add-on
  directory, and exists.
- `changelog` describes the current release for the store detail sheet.
- Keep test/sample files out of the package; `README.md` and hidden files are not zipped.

See the [Jump Browser add-on guide](https://github.com/algehq/jump/blob/master/ADDONS.md)
for the complete extension API and permission reference.
