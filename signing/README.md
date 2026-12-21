# Debug signing key

`debug.keystore.b64` is a deliberately public debug keystore (standard
android/androiddebugkey credentials) so every CI test build is signed with
the SAME key and installs over the previous one. It must never be used for
a public release: before launch, switch CI to a private release keystore
stored in GitHub secrets (the build already reads DOSSIEH_* env vars).
