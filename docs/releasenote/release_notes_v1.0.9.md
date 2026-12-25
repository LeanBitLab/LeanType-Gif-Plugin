### 💖 Support Our Work

Keep LeanType fast and independent. As a community-funded, open-source project, we rely on users like you to stay alive. If this plugin saves you time, consider backing us on [GitHub Sponsors](https://github.com/sponsors/LeanBitLab) or [Open Collective](https://opencollective.com/leanbitlab-org) or simply share it with a friend!

## GIF Plugin 1.0.9

### Changed
- **Large GIFs**: A GIF over the size limit is sent in a smaller version instead of failing.

### Fixed
- **Saved API keys**: An error in the phone's key store no longer deletes them.
- **Stalled pages**: One preview that does not load no longer fails the whole page, and previews under Recent are loaded again instead of staying blank.
- **Imports**: Rotated photos are imported upright, unsupported files are refused, and turning the screen keeps the selection and the result.
- **Renaming a pack**: Packs with the same name in other categories keep their name.

### Maintenance
- **Release signing (#12)**: A release is only published if it is signed with the release key.
- **Checked pull requests**: Unit tests and a debug build now run on every pull request.

### Download by Architecture

| Architecture | File | For |
|:---|:---|:---|
| all | `gif_plugin.apk` | Every device |

Import it in LeanType under `Settings → Plugins`.
