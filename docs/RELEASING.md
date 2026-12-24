# Releasing

## Source repository

Pull requests run validation and compile service debug builds without signing secrets.
Nothing built here is published.

## Distribution repository

`algehq/jump-addons-repo` contains generated files only:

```text
repo.json              # catalog consumed by Jump
addons/<id>.json       # per-add-on manifests, including version history
index/...              # optional schema-2 shards (future)
```

Binaries live in shared bucket GitHub Releases, not in Git history. Each release bucket
holds at most 50 add-ons and all of their published versions, keeping the release list small
at hundreds or thousands of add-ons:

- release tag: `artifacts-000`, `artifacts-001`, ...
- assignment: recorded as `release_tag` in the add-on's distribution manifest and never moved
- asset name: `<id>-<versionCode>.zip` or `<id>-<versionCode>.apk`
- asset URL: `https://github.com/algehq/jump-addons-repo/releases/download/<release_tag>/<file>`

To publish, run the `Publish add-ons` workflow in the distribution repository (protected
environment `addons-release`). It:

1. checks out a commit of `algehq/jump-addons`;
2. reuses already-published versions whose `versionCode` is unchanged;
3. builds new versions (ZIPs, signed release APKs);
4. uploads immutable assets to the add-on's release;
5. writes per-add-on manifests and the catalog;
6. commits the index change to the distribution repository.

The asset upload happens before the index commit. Old versions are never overwritten or
removed automatically. To publish a change, bump `versionCode` in `addon.json`; reusing a
published `versionCode` with a different version or artifact is rejected.

Repository schema 1 is used while current Jump versions only understand schema 1. Once Jump
supports the sharded schema-2 index, pass `--schema 2` in the publish workflow.
