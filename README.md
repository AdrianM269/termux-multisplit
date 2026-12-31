# Termux:MultiSplit

A minimal Android companion plug-in prototype for the GitHub pre-release of Termux. It launches Termux and its optional feature splits, and manages a set of APK splits for the companion app itself.

The Android application ID is `com.termux.multisplit`; the shared Android user ID remains `com.termux` for Termux plug-in compatibility.

## Target and signing

The target is the Termux GitHub pre-release **v0.119.0-beta.3**. Because a Termux plug-in shares the `com.termux` Android user ID, Android requires the plug-in and Termux to have matching signing certificates. The beta APKs are GitHub debug builds signed with Termux's community/test key. Termux explicitly labels this key untrusted: use it only for local testing with a matching GitHub debug/pre-release Termux build. It is not an official release key. Do not mix this APK with F-Droid, Play Store, or other differently signed Termux installations. Do not uninstall an existing Termux installation to test this without backing up its data first.

The app uses the legacy shared-user-ID pattern from current Termux plug-ins.

## Build

Requirements: JDK 17, Android SDK Platform 35, Android Build Tools 35.0.0, and network access to Gradle/Maven/Google SDK repositories.

```sh
./gradlew assembleDebug
```

The base APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The GitHub Actions **Build** workflow builds the base, webdroid, app-build, shizuku, secure-settings, run-command, file-manager, and github feature APKs, signs and verifies all of them with the pinned Termux beta test key, and uploads the base APK plus a ZIP containing `base.apk` and all feature APKs (`feature_webdroid.apk`, `feature_app_build.apk`, `feature_shizuku.apk`, `feature_secure_settings.apk`, `feature_run_command.apk`, `feature_file_manager.apk`, `feature_github.apk`). The keystore is downloaded to the runner's temporary directory and is never uploaded.

For local signed builds that need to install beside the beta, obtain `testkey_untrusted.jks` and the debug signing values from the **same pinned upstream tag** (`termux/termux-app` `v0.119.0-beta.3`). Set `TERMUX_TEST_KEYSTORE`, `TERMUX_TEST_KEY_ALIAS`, `TERMUX_TEST_STORE_PASSWORD`, and `TERMUX_TEST_KEY_PASSWORD` in your local environment before running Gradle. Never commit a private release key or its credentials; for in-app builds, select the keystore file and enter its alias/passwords in the App Build menu. Without these variables, Gradle uses its normal debug key and the APK will not install beside the GitHub beta.

## Install and try

1. Install Termux v0.119.0-beta.3 from the [official GitHub pre-release](https://github.com/termux/termux-app/releases/tag/v0.119.0-beta.3), if that is the intended test environment.
2. Download the release asset `Termux-MultiSplit-v1.0.0.apk` (the base APK) and install it, or download the APK-set ZIP for the full split package set. Confirm Android's installer prompt.
3. Launch **Termux:MultiSplit**. The base app uses a pure-black theme. The top-left menu icon opens the split-management sidebar, and the terminal icon in the top-right launches Termux. Use **Install/Update Splits** in the sidebar to add `feature_webdroid.apk`, `feature_app_build.apk`, `feature_shizuku.apk`, `feature_file_manager.apk`, `feature_github.apk`, or any capability split. Installed features appear as rounded-square tiles in a four-column grid on the **Home** tab. The bottom navigation has **Home**, **Tools**, **Splits**, and **Settings** tabs: **Tools** hosts the permission dashboard, **Settings** controls the built-in Shizuku privileged installer, and **Splits** is a placeholder for now. **Splits Info** in the sidebar lists only installed splits; each split's title, description, and version are read from that split APK itself.

## App Build split

Split modules live under `splits/` (`feature_webdroid`, `feature_app_build`, `feature_shizuku`, `feature_secure_settings`, `feature_run_command`, `feature_file_manager`, `feature_github`) and can be built one at a time, e.g. `./gradlew :splits:feature_webdroid:assembleDebug`. `feature_app_build` adds an **App Build** menu that runs Gradle from the installed Termux toolchain. When a split module carries its own `build.sh`, App Build runs that recipe verbatim (`bash <split>/build.sh`), so in-app builds match the verified manual Termux build exactly; splits without one use App Build's own Gradle invocation. Pick a cloned repository folder, tap **Build Base** (`:app:assembleDebug`), tap the **Build <split>** button for one split from its `splits/` folder, or use **Create Standalone App**. Select a signing key with **Select Split Key** for **Build Base** and the per-split builds, and optionally with **Select Standalone Key** for **Create Standalone App**. Each button opens a keystore file picker (starting in `~/.termux-keystore`) and asks for the key alias, keystore password, and key password; the selection is stored in app preferences and passed to Gradle. If no standalone key is selected, standalone builds use Gradle's normal default debug signing. After a successful build, **Install Built APK** installs the produced APK through the built-in Shizuku bridge when Shizuku is running and authorized, and otherwise launches the system installer for confirmation.

Asset Studio is available from the same **App Build** menu. **Open Asset Studio** turns a picked image or vector XML (including pasted XML and Material Icons) into `drawable`/`mipmap` PNGs at base, mdpi–xxxhdpi sizes, with circle/square/rounded shapes, background color, foreground scale, and rounded-corner controls. **Browse Material Icons** opens the bundled Material Icons archive (6,862 vectors in baseline, outline, round, sharp, and twotone styles), lets you search and preview them, and copies or recolors a vector directly as XML into the target repo module's `src/main/res/drawable` or `src/main/res/mipmap` folder. The target is the repo path already selected in App Build plus a module path (`app` for base, or `splits/feature_xyz` for a split), editable on the Asset Studio or Material Icons screen and remembered in `asset_studio_prefs`. Asset Studio and Material Icons are ported from AndroidCodeStudio's Asset Studio (GPL-3.0).

## File Manager split

`feature_file_manager` adds a dark file manager under the shared Termux UID, so it opens Termux home (`/data/data/com.termux/files/home`) by default and can browse the Termux prefix, internal shared storage (with All files access), Downloads, and the filesystem root.

- Browse with tappable breadcrumbs, an Up button, a slide-out drawer of locations and bookmarks, hidden-file toggle, and sorting by name, size, date, or type.
- Long-press items for multi-select. Selection actions copy, move, delete, share, compress to ZIP, extract ZIP/tar archives, rename, open with another app, and show properties (including permissions and SHA-256).
- Create folders and files, filter by recursive name search, follow symlinks without looping, paste with replace or keep-both conflict handling, and edit text files or view images in built-in viewers.
- A read-only content provider exposes files as `content://` URIs for sharing and external open-with intents without exposing raw paths.

## GitHub split

`feature_github` is a dark GitHub workspace backed by the installed Termux `gh` and `git` CLIs under the shared UID. It runs `gh`/`git` directly with argument lists (no shell concatenation) using the Termux environment (`$HOME`, `$PREFIX`, `LD_LIBRARY_PATH`, CA certificates, and non-interactive `GH_PROMPT_DISABLED`/`GIT_TERMINAL_PROMPT=0`).

- Pick a repository folder from a built-in folder browser, enter a path, or clone with `gh repo clone owner/repo [folder]` into a chosen parent folder. Recent repositories and the last opened repo are remembered.
- The repository dashboard shows the current branch, upstream tracking, ahead/behind counts, changed/staged/unstaged counts, and latest commit, with **Fetch**, **Pull**, **Push**, **Branches**, **Termux**, and **Open GitHub** actions. Push automatically sets the upstream (`git push -u origin <branch>`) when needed; pull uses `--ff-only`.
- The **Changes** tab lists staged, unstaged, untracked, and conflicted files. Tap a file to preview its staged/unstaged diff, edit it, stage/unstage it, discard changes (or delete an untracked file), or copy its path. Global **Stage all** / **Unstage all** and a commit dialog collect summary and optional description; if Git identity is missing, a local `user.name`/`user.email` dialog saves it to the repo first. After committing, the app offers to push.
- The built-in diff viewer colorizes added/deleted lines and hunk headers, toggles staged vs. unstaged when both exist, and shows commit diffs from **History**.
- The built-in text editor handles UTF-8 text files up to 2 MB, preserves UTF-8 BOM and CRLF line endings, creates new files from the **Files** tab, warns before discarding unsaved edits, and tracks changed files against `git status`.
- **Branches** lists local and remote branches, checks out or creates branches, and lets you start a pull request from a feature branch.
- The **GitHub** tab uses `gh pr list` / `gh issue list` for open pull requests and issues, opens them on GitHub, checks out a PR with `gh pr checkout`, and creates a PR with `gh pr create` (optionally pushing the current branch first). If `gh auth status` is not signed in, the onboarding card offers a **Sign in with gh** action that opens `gh auth login` inside Termux.
- The **Releases** tab lists up to 30 releases with their tag, status, date, and assets using the GitHub API through `gh`. **New Release** creates a release with `gh release create` (tag, optional title/notes, target branch or commit, draft and pre-release options). Both new releases and existing releases can upload selected files with `gh release upload` (optionally overwriting same-name assets). Files can be picked from the repository with a multi-select file browser (including build outputs) or from device storage through Android's document picker; device files are staged in the app cache for upload and cleaned up after success.
- The GitHub split uses a slightly compact UI scale so the dashboard, five tabs, lists, diffs, editor, and pickers fit smaller screens cleanly.
- If the selected repo has no `github.com` remote, local Git features still work and the GitHub and Releases tabs explain that no GitHub remote is configured.

## Shizuku privileged installer and capability-test splits

The base app includes a built-in Shizuku installer bridge adapted from vvb2060/PackageInstaller (Apache License 2.0), using Shizuku API/provider 13.1.5 and LSPosed HiddenApiBypass 6.2. When Shizuku Manager is running and MultiSplit is authorized, base updates, feature split installs/removals, built APKs, and downgraded package sets are committed through Shizuku with the required install flags instead of using the separate Shizuku Package Installer app. When Shizuku is unavailable or unauthorized, MultiSplit falls back to the normal system installer (downgrades without Shizuku still offer the APK share handoff).

1. Install Shizuku Manager (`moe.shizuku.privileged.api`) and start Shizuku (root or ADB).
2. Open **Settings** in MultiSplit, or install the `feature_shizuku` split and open **Shizuku**, then tap **Request Shizuku permission** and approve the prompt in Shizuku Manager. The status card shows manager/service state, app permission, shell install permission, and whether the privileged installer is ready.
3. Use **Update Base Apk**, **Install/Update Splits**, **Remove Split**, or **Install Built APK** as usual. When ready, the operation is performed through Shizuku. If the app is not yet authorized while Shizuku is running, MultiSplit offers to authorize or use the system installer.

`feature_shizuku` provides the status and authorization UI; the privileged installer itself lives in the base app. Its `assets/split_info.properties` declares `required_permissions=moe.shizuku.manager.permission.API_V23` (Shizuku's `API_V23` permission). Because Android evaluates permissions per package, the base manifest is the canonical permission set: when a selected or launched split declares permissions missing from the installed base, the launcher explains the missing permissions and asks whether to rebuild the base now. Answering **Yes** adds the permissions to `app/src/main/AndroidManifest.xml`, rebuilds the base with the configured split signing key and Termux Gradle toolchain, and installs the rebuilt base with the selected/installed splits. Declaring the manifest permission still requires authorizing the app inside Shizuku Manager.

When a split is removed with **Remove Split**, the launcher checks its declared permissions. Any permission that is declared in the base, isn't a core base permission, and isn't required by any remaining installed split is offered in a dialog: **Rebuild without** removes those permissions from the base manifest, rebuilds the base with the same signing key/toolchain, and installs the rebuilt base with the remaining splits; **Keep permissions** removes only the split and leaves the base manifest untouched; **Cancel** does nothing.

Two small capability-test splits exercise the same automatic base-permission flow:

- `feature_secure_settings` — `android.permission.WRITE_SECURE_SETTINGS`
- `feature_run_command` — `com.termux.permission.RUN_COMMAND`

Each opens a small status screen showing whether its permission is declared in the base manifest and granted by Android. They are placeholders for future integrations.

## Permission dashboard and split tile metadata

The **Tools** tab shows every permission declared by the installed base APK along with whether Android requests it and whether it is granted. For an ungranted runtime or special permission it offers a shortcut to the relevant system screen (overlay, all-files access, unknown-source install, notification/media runtime dialogs); other permissions offer a **Copy cmd** button that copies `pm grant com.termux.multisplit <permission>` to the clipboard for ADB, root, or Shizuku. A refresh button re-reads the base manifest and grant state.

Home tiles are entirely metadata-driven: every split APK carries `assets/split_info.properties` with `title`, `description`, optional `required_permissions`, `activity` (fully qualified launcher activity), `tile_color` (hex), and `tile_icon` (asset file name). The icon PNG is read from the split APK's `assets/` directory, so `MainActivity` contains no hardcoded split list, labels, icons, colors, or activity class names. Missing metadata falls back to the split name, a generated color, a generic tile icon, and a toast if no activity is declared.

## WebDroid Browser split

`feature_webdroid` packages the **WebDroid** browser automation app (ported from `AdrianM269/webdroid`, MIT; a fork of `takafu/webdroid`) as an on-demand dynamic feature split. Like every split, its title and description live inside the split APK at `assets/split_info.properties`, and its version comes from its own manifest. Its HTTP control API is the upstream WebDroid API.

1. Install or update `feature_webdroid.apk` with the matching base version code via **Install/Update Splits**, or install the full APK set.
2. Tap the **WebDroid Browser** tile on the Home tab. This starts the floating browser bubble and the automation HTTP server on `http://127.0.0.1:8765`. Termux runs in the same device network namespace, so it can call `http://127.0.0.1:8765` directly without `adb reverse`.
3. Grant **Display over other apps** to Termux:MultiSplit for the floating bubble (Settings → Apps → Termux:MultiSplit → Display over other apps, or `appops set com.termux.multisplit SYSTEM_ALERT_WINDOW allow` with adb/root). The HTTP API still responds if the bubble cannot be shown.
4. Check it from Termux: `curl http://127.0.0.1:8765/health`, then e.g. `curl -X POST http://127.0.0.1:8765/navigate -H 'Content-Type: application/json' -d '{"url":"https://example.com"}'` followed by `/snapshot`, `/screenshot`, `/html`, `/eval`, or `/logs`.

On Android 13 and newer, foreground-service and restore notifications need notification permission (`pm grant com.termux.multisplit android.permission.POST_NOTIFICATIONS`); the automation API works without it. The base manifest allows cleartext traffic so WebDroid can load local HTTP previews (for example a loopback server started in Termux).

## Import and manage APK sets on Termux

1. Download and extract `Termux-MultiSplit-v1.0.0-apk-set.zip` on the device. Keep selected APKs together (`base.apk`, `feature_webdroid.apk`, `feature_app_build.apk`, `feature_shizuku.apk`, `feature_secure_settings.apk`, `feature_run_command.apk`, `feature_file_manager.apk`, `feature_github.apk`).
2. Open the sidebar (top-left menu icon) in the launcher, tap **Update Base Apk**, and select `base.apk` plus any feature APKs to add or replace. Installed splits that are not part of the selection are preserved automatically, so selecting only a new base keeps the current feature splits. If the new base changes version code, select matching split APKs too or remove the old splits first.
3. To add or update features without removing other installed splits, tap **Install/Update Splits** in the sidebar and select one or more feature APKs only. To remove a split, tap **Remove Split** and choose it. The base app cannot be removed through this action.

The importer reads each APK's binary manifest directly, so split APKs work on Android 17 where `PackageManager.getPackageArchiveInfo()` can return null for splits. It checks the application ID, split names, duplicate splits, and matching version codes before staging the APKs. Feature updates must match the installed base version, and preserved installed splits must match the selected base version. When a selected package set has a lower base version, the launcher installs it through the built-in Shizuku bridge when Shizuku is running and authorized, setting the install reason and downgrade flags on the privileged session. If Shizuku is not available or authorization is denied, the launcher hands its APK URIs to Android's share sheet; the selected installer must accept multiple shared APKs, and a compatible signing certificate is still required.

Split import, split removal, and process-preserving UI refresh were tested on-device on Android 17 with Termux v0.119.0-beta.3. Android may still restart the process for full package-set replacements or split removals; the activity is restored and refreshes its installed-split state automatically.
