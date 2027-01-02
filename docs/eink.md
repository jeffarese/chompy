# Maintaining the E-Ink fork

The Android package is `com.jeffarese.chompy.eink`. Keep the signing key and app ID stable across updates. The E-Ink branch tracks the original Chompy history through merge commits.

## Sync with upstream

From a clean, up-to-date `eink` checkout, run `python3 scripts/sync-eink.py`. It fetches the author's main branch, merges it locally and increments the E-Ink version. It never pushes. It also works when GitHub hides the manual workflow because the default branch is the original main branch.

A version-only conflict in the upstream Gradle file is handled automatically. If there are other conflicts, inspect `git status` and resolve them before continuing. For a manual resolution, keep the E-Ink application ID and update repository, increment the version code above both branches and check the four-part version name. Review the merge before pushing. A push to `eink` starts the signed APK release workflow.

## Preview integration

Keep terminal-specific behavior in `EinkTerminalPreview.kt` and playback in `EinkMedia.kt`. The existing TerminalView interceptor must consume a recognized media tap before a remote mouse event can be sent. Resolve filenames asynchronously and keep lookup failures on the phone. Never infer a file from only a suffix match against a longer filename.

Run `./gradlew :app:testDebugUnitTest --tests '*EinkMediaTapTest'` after preparing the font and theme as in the E-Ink workflow. On an Apple silicon Mac also run `./gradlew :app:testDebugUnitTest --tests '*EinkTerminalTapTest'`. The touch test uses the checked-in macOS terminal engine. Verify a wrapped filename, duplicate filenames, a missing file, ordinary terminal buttons and startup recovery on the phone.
