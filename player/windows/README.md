# Elohim 777 Player for Windows

Installable PC version of the Elohim 777 music and video player.

The Windows build is an NSIS setup program, `Elohim777-Player-Setup.exe`. It adds a Start menu shortcut and a desktop shortcut. Music stays on the computer. Nothing is uploaded.

## Use

1. Download `Elohim777-Player-Setup.exe` from Releases.
2. Run it and choose an install folder if you want one.
3. Open **Elohim 777 Player**.
4. Use **Load Folder** or **+ Files** once. Those folders are scanned again the next time you open the player, and playlists stay on the computer.

WAV, MP3, FLAC, OGG, M4A, AAC, and Opus play in the window. Keyboard media keys control play, next, and previous.

## Build

```bash
npm install
npm start
npm run dist
```

`npm run dist` on Windows writes the installer to `dist/`.
