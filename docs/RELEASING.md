# Releasing

## Source repository

Pull requests run validation and compile service debug builds without signing secrets.
Nothing built here is published.

## Distribution inside the same repository

`main` stays source-only. Generated distribution files live as single-commit snapshots on
the separate orphan branch `repo`, which GitHub Pages deploys:

```text
repo.json              # catalog consumed by Jump
addons/<id>.json       # per-add-on manifests, including version history
index/...              # optional schema-2 shards (future)
```

Jump consumes it at:

```text
https://algehq.github.io/jump-addons/repo.json
```

The same snapshot also carries the static landing page from `site/`, served at
`https://algehq.github.io/jump-addons/`. The page loads the catalog in the browser (supporting
both schema 1 and sharded schema 2), has no external dependencies, and builds Jump deep
links for adding the repository (`jump://addons/repo?url=...`) and direct installation
(`jump://addons/install?repo=...&id=...`) alongside manual download links; the Jump-specific
actions are shown only on Android browsers so desktop pages stay focused on copy/download.

Binaries live in shared bucket GitHub Releases on this repository, not in Git history. Each
release bucket holds at most 50 add-ons and all of their published versions, keeping the
release list small at hundreds or thousands of add-ons:

- release tag: `artifacts-000`, `artifacts-001`, ...
- assignment: recorded as `release_tag` in the add-on's distribution manifest and never moved
- asset name: `<id>-<versionCode>.zip` or `<id>-<versionCode>.apk`
- asset URL: `https://github.com/algehq/jump-addons/releases/download/<release_tag>/<file>`

To publish, bump `versionCode`/`version`/`changelog` in `addon.json`, push source to `main`,
and manually run the `Publish add-ons` workflow (protected environment `addons-release`). It:

1. restores the previous snapshot from the `repo` branch;
2. reuses already-published versions whose `versionCode` is unchanged;
3. builds new versions (ZIPs, signed release APKs);
4. uploads immutable assets to the bucket release;
5. writes per-add-on manifests and the catalog and copies the static landing page from
   `site/`;
6. force-pushes a new single-commit snapshot to `repo`, which Pages deploys.

The asset upload happens before the index snapshot push. Old versions are never overwritten
or removed automatically. Reusing a published `versionCode` with different content is
rejected. The `repo` history is disposable because it is generated output; source history
stays on `main`.

Repository schema 1 is used while current Jump versions only understand schema 1. Once Jump
supports the sharded schema-2 index, pass `--schema 2` in the publish workflow.
