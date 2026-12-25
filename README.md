# Jump Add-ons source

Source repository for official Jump Browser add-ons. `main` contains **only add-on source
code and build tooling**. Built ZIPs/APKs are published to this repository's GitHub
Releases, and the generated Jump repository index is deployed from the isolated `repo`
branch to GitHub Pages:

- Landing page: <https://algehq.github.io/jump-addons/>
- Add-on repository URL in Jump: `https://algehq.github.io/jump-addons/repo.json`

On Android browsers the landing page offers **Open in Jump** (`jump://addons/repo?url=...`)
to add the repository and **Install in Jump** (`jump://addons/install?repo=...&id=...`) to
install an add-on directly without adding the repository. Desktop browsers only show the
repository copy action and manual download links for each extension ZIP or service APK.

<p align="center">
  <img src="site/assets/jump-addons-mobile.png" alt="Jump Add-ons in Jump Browser" width="320">
</p>

## Layout

Add-on types are kept strictly separate:

```text
extensions/    Extension add-ons (ZIP packages: addon.json + JS/CSS)
services/      Service add-ons (Android APK modules)
tools/         Validation, packaging and index generation
docs/          Signing and release policy
```

Every add-on lives in its own directory under the directory for its type:

```text
extensions/<slug>/addon.json
services/<slug>/addon.json
```

Do not place service source under `extensions/` or extension source under `services/`.
The validator rejects a manifest whose `type` does not match its top-level directory.

## Adding or updating an add-on

1. Edit the source under `extensions/<slug>/` or `services/<slug>/`.
2. Update `addon.json` (both `version` and `versionCode`).
3. Set `changelog` in `addon.json` for that release.
4. Run validation:

   ```bash
   python3 tools/jump_addons.py validate
   ```

For an extension, `addon.json` is the Jump extension manifest. For a service add-on,
`addon.json` is the canonical metadata used for the APK version/package, the generated
runtime service manifest, and the repository entry.

## Building and publishing

Built files are never committed to `main`. Publishing is handled by the protected
`Publish add-ons` workflow in this repository, which builds changed add-ons, signs service
APKs, uploads versioned assets to GitHub Releases and pushes a generated index snapshot to
the `repo` branch. `repo` and its history contain generated output only and are never part
of the source tree.

Local preview of extension packaging:

```bash
python3 tools/jump_addons.py validate
python3 tools/jump_addons.py build --skip-services \
  --repo-dir /tmp/jump-addons-preview \
  --artifacts-dir /tmp/jump-addons-artifacts
```

Local service builds need the signing environment described in [docs/SIGNING.md](docs/SIGNING.md).

## Compatibility

The current distribution index uses repository schema 1 so installed Jump versions can
consume it. The tooling also supports generating a schema-2 sharded index for large
repositories once the host supports it. Add-on API version is `2`.

See [docs/RELEASING.md](docs/RELEASING.md) for the release flow,
[docs/SIGNING.md](docs/SIGNING.md) for the service signing policy, and the
[Jump Browser add-on guide](https://github.com/algehq/jump/blob/master/ADDONS.md) for the
host API, manifest format and permission reference.
