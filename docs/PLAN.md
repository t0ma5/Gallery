# Plan

Gallery (`gallery.app`) is a new gallery app for Android 11 and up. It has the look of NoteSync and the core features of
[Tomato Gallery](https://github.com/t0ma5/tomato-gallery), which it should replace one day. English only, dark by default.
No internet permission, no Google Play services, no ads, no tracking.

A step is done when its tests are green on GitHub. "Phone" means that only a real phone can confirm it.

## Steps

1. **Start**: project, tests with screenshots, look, photo access, all photos by date, folders, viewer with zoom, 20,000 photos.
2. **Viewer**: video, details, share, open with, open from other apps, HEIC, AVIF, JPEG XL, animated pictures, motion photos.
3. **Select**: several at once, bin with undo, favorites, restore, empty the bin.
4. **Change**: move, copy, rename, new folder, rotate, set as wallpaper.
5. **Find and hide**: search, sorting, hidden folders, app lock, picker for other apps.
6. **Editor**: crop, rotate, resize, tone sliders, filters, draw, text and emoji.
7. **The rest of Tomato Gallery**, see the table.

## Features of Tomato Gallery

| Feature | Step | Note |
|---|---|---|
| Grid, columns, folders, favorites, videos | 1 | |
| Pinch zoom, orientation, wide colors | 1, 2 | |
| Video player: speed, mute, exact seek | 2 | |
| HEIC, AVIF, JPEG XL, Ultra HDR, GIF, animated WebP | 2 | AVIF needs Android 12, the system decodes it |
| Motion photos: play, save the clip | 2 | |
| Undo delete, bin | 3 | The bin of Android, not one of its own |
| Favorites | 3 | Those of Android |
| Move, copy, rename, rotate without quality loss | 4 | |
| Search, sorting, hidden folders, app lock | 5 | Hidden inside this app only |
| Pick a photo for another app | 5 | |
| Photo editor | 6 | |
| Remove the location or all metadata, also when sharing | 7 | |
| Duplicate finder | 7 | By content, SHA-256 |
| Slideshow, print, collage | 7 | |
| Video trim, save a frame | 7 | |
| Tags | 7 | Kept in the app |
| JPEG optimize | 7 | mozjpeg |
| Copy text from a photo (OCR) | 7 | About 20 MB |
| 360° panoramas | 7 | |
| Widget, launcher shortcuts | 7 | |
| Stacks (RAW+JPEG, bursts), folder tree | later | |

## Choices

- **Android 11 and up.** Its bin and its favorites replace the private ones, where Tomato Gallery had many of its bugs.
- **No access to all files.** The app shows what Android's media index knows. Folders with a `.nomedia` file are not in it.
- **Licence GPL-3.0**, because code of Tomato Gallery is reused.
- **Compose, one activity**, no database for photos: Android's index is the source, read again when it changes.
- **Coil** loads pictures, **Telephoto** zooms them in tiles, **Media3** plays videos. Grid pictures come from Android's own thumbnails.
- **Newest stable libraries**, alphas only where nothing else exists.
