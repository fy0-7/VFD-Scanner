# VFD Scanner

Android app that scans VFD nameplate stickers (Inovance, DLIFT, Monarch), reads the **model** and
**serial number**, and keeps a log with **one sheet per model**. Exports to Excel with a link to each
sticker photo.

## How a serial number is trusted

1. The **barcode** on the sticker is decoded (barcodes have a checksum, so they are the source of truth).
2. The **printed S/N** text is read at the same time and must agree with the barcode.
3. The same model + serial must be seen in **3 frames in a row** before the app captures by itself.
4. The barcode is read **again on the full-resolution photo**.

If all of that passes, the scan is marked *Barcode + printed S/N*. If anything is missing or different
(no barcode, unreadable text, mismatch, edited by hand), the app highlights confusable characters
(O, I, B, S, Z, D, Q, G) and will not save until you tick that you compared every character.
The exported Excel shows how each serial was checked.

A serial number can only exist once in the whole log (enforced by the database). Scanning one that is
already logged shows both entries side by side: keep the saved one, replace it, or edit either.

## Using it

- **Update code**: tap the bar at the top of the camera and type it once. Every scan uses it until you change it.
- **Light**: turns on the torch for dark panels.
- **Log**: tabs per model, search, tap an entry to view the photo, edit or delete it.
- **Export to folder**: pick a folder. It creates `VFD Log <date>/VFD Log.xlsx` plus `photos/<MODEL>/<SERIAL>.jpg`.
  The "Open photo" links are relative, so keep the .xlsx next to the photos folder.
- **Share as ZIP**: the same folder zipped, ready for WhatsApp, email or Drive.

Everything runs on the phone and works offline (barcode and text models are bundled).

## Building

**Android Studio:** File › Open this folder, let Gradle sync, then Run on your phone.

**GitHub:** push this folder to a repository. The *Build APK* workflow runs the label-reader tests
and builds `app-debug.apk`; download it from the run's **Artifacts**.

Requires Android 8.0+.
