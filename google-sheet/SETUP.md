# Connecting VFD Scanner to a Google Sheet

Done once, by the Sheet owner (about 10 minutes). The phones only need the connection code at the end.

## 1. Create the Sheet

1. Open Google Drive › **Shared drives › Faisal's Files**.
2. **New › Google Sheets**. Name it, for example, **VFD Log**.

Leave it empty: the script creates one tab per model, in the Dash table style, the first time a phone uploads.

## 2. Add the script

1. In the Sheet: **Extensions › Apps Script**.
2. Delete everything in `Code.gs` and paste the contents of [`Code.gs`](Code.gs).
3. Click the gear icon (**Project Settings**), tick **Show "appsscript.json" manifest file in editor**,
   go back to the editor, open `appsscript.json` and replace its contents with [`appsscript.json`](appsscript.json).
4. Click **Save** (disk icon).

## 3. Publish it as a web app

1. **Deploy › New deployment**.
2. Gear icon next to "Select type" › **Web app**.
3. Execute as: **Me**. Who has access: **Anyone**.
4. **Deploy** › **Authorize access** › choose your account › allow.
   (If Google shows "Google hasn't verified this app": **Advanced › Go to … (unsafe)**. It is your own script.)

"Anyone" lets the phones send scans without a Google sign-in. They still need the secret connection code,
and the script only accepts requests that carry it.

> If Deploy doesn't offer "Anyone", your Google Workspace admin has blocked public web apps. Ask IT to allow
> Apps Script web apps with access "Anyone" for this script.

## 4. Get the connection code

1. Go back to the Sheet and reload the page.
2. A **VFD Scanner** menu appears. Choose **Show connection code** (the first time it asks for permission again).
3. Copy the code. It looks like `https://script.google.com/macros/s/…/exec#a1b2c3…`.
4. Send it to the team privately (it works like a password).

## 5. On each phone

Open the app › **⚙ Settings** › enter **name**, pick **city**, paste the **connection code** › **Test connection** › **Save**.

Scans then upload by themselves whenever there is internet. **Log** shows *In Sheet ✓*, *Waiting to upload* or a problem
to resolve for each entry.

## Moving the Sheet later

- **Move** the Sheet (and the **VFD Scanner Photos** folder next to it) to the new place. The script and the
  connection code stay the same.
- If you make a **copy** instead, the copy is a new script: deploy it (step 3) and share its new connection code.

## Changing the script later

Paste the new code, then **Deploy › Manage deployments › ✏ Edit › Version: New version › Deploy**.
The connection code stays the same.

## Security

**VFD Scanner › Make a new connection code** stops every old code at once. Use it if the code leaks or someone
leaves the team, then share the new one.
