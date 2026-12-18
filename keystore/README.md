# Signing key (private)

This folder holds the key that signs the APKs. Git ignores everything here except this note, so the key never goes to GitHub.

Put two files here, from the separate signing-keys download:

- `debug.keystore`
- `signing.env`

Keep using this same key for every update. Android only installs an update over the app on your phone when it is signed with the same key. If the key is lost, you have to uninstall and reinstall.

Back it up somewhere private, such as a password manager or an encrypted drive.
