# Core Patch N

Core Patch N is the official successor to the original Core Patch module, which is an Xposed module that modifies the behavior of Android's package manager service. It can bypass app downgrade restrictions, APK signature checks, and other installation restrictions.

## App exclusions

Use **Blacklist Apps** in the menu to select apps to exclude. Save and restart
the device to apply changes. Search by app name or package name below the
description; selected matches stay at the top and hidden selections are retained.
See [Blacklist Apps](BLACKLIST.md) for behavior,
the shared-state exception, and validation details.

## Requirements

- Android 9 and above
- Xposed framework which supports libxposed API 101

## License

This project follows GNU General Public License v2.0.
