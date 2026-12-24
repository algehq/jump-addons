# Service add-on signing policy

Jump pins the APK signer of a service add-on the first time it is installed. An update
signed by a different key is rejected as `Signature mismatch`, and the installed add-on is
disabled. Losing the official signing key therefore breaks updates for every official
service add-on that used it.

## Official key

The official repository uses one long-lived Android application signing key for all official
service add-ons. Contributors submit source only; they never receive the official private
key and do not sign pull requests.

The key:

- is generated once and stored as the protected GitHub Actions environment secret
  `ADDON_KEYSTORE_BASE64` in `algehq/jump-addons-repo`;
- its passwords/alias are stored as environment secrets `ADDON_KEYSTORE_PASSWORD`,
  `ADDON_KEY_ALIAS` and `ADDON_KEY_PASSWORD`;
- is injected only into the `addons-release` environment job of the distribution
  repository's publish workflow;
- is never stored in `jump-addons`, `jump-addons-repo` or Jump Browser;
- is backed up offline as an encrypted keystore in at least two safe places.

Pull-request CI never has access to the signing environment and only builds debug APKs for
compilation checks. The publish workflow refuses debug-signed APKs and unsigned release
APKs.

## Rotation

Do not rotate the key casually. A new key requires users to uninstall and reinstall each
service add-on, losing its app data. If the key is compromised, new `applicationId`s or an
explicit migration plan are safer than silently replacing the key. Multiple keys per team
can be introduced later if independent maintainers need separate trust boundaries.

## Extension add-ons

Extension ZIPs have no APK signature. They are protected by repository HTTPS, commit
provenance and the SHA-256 recorded in the repository index. Do not reuse the service
signing key for anything else.

## Unofficial repositories

Unofficial authors choose and manage their own service signing keys. Jump pins the signer
per installed add-on and does not require a central authority. Never upload a private key to
a repository; use the author's own protected CI secret or release machine.
