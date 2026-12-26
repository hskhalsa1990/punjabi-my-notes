# MyNotes

A private, offline notes app for Android, written in Kotlin. Interface in ਪੰਜਾਬੀ, English and Français.

![3D architecture of MyNotes](architecture_3d.png)

## Features

| Area | What you get |
|---|---|
| Writing | Bold, italic, highlight, checklists, templates, `[[note links]]`, voice typing, read aloud |
| Organising | Folders, #tags, colours, pin, archive, Trash, calendar, search highlight |
| Privacy | App PIN and fingerprint, password lock for notes (text, photos, audio), in-app camera |
| Backup | Zip backup with optional password, weekly auto backup, Markdown / TXT import and export |
| Extras | Photos, drawing, audio, reminders, PDF, note history, widget, Quick Settings tile |

Note titles are not encrypted. Exported Markdown / TXT files are not encrypted.

## Requirements

Android 5.0 or newer. The Quick Settings tile needs Android 7.0 or newer.

## Build

1. Push to GitHub. The **Build APK** workflow runs on every push.
2. Open **Actions**, pick the latest run and download **MyNotes-APK**.

For a permanent signing key, add the repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Never commit the keystore.

Tools: JDK 11, Gradle 7.5.1, Kotlin 1.7.22.

## Author

Harpreet Singh ([hskhalsa1990](https://github.com/hskhalsa1990))
