# Plan

Gallery (`gallery.app`) is a new gallery app for Android 11 and up. It has the look of NoteSync and the core features of
[Tomato Gallery](https://github.com/t0ma5/tomato-gallery), which it should replace one day. English only, dark by default.
No internet permission, no Google Play services, no ads, no tracking.

A step is done when its tests are green on GitHub.

**25 December 2026:** all seven steps are written and their tests are green. Nothing has been tried on a real phone yet.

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
- **Access to all files** is asked for once and optional (owner, 25 December 2026). With it photos can be moved to any folder but
  the private ones of other apps, and Android no longer asks before each change; the app itself still asks before something
  is deleted for good. The app goes on showing what Android's media index knows: folders with a `.nomedia` file are not in it.
  Google Play allows this access only to few kinds of apps, so a release there would need a version without it.
- **Folders are tiles** without space between them, 2 to 5 in a row by pinching, or a list. Name, number of files and size are
  inside the picture, and each can be turned off. A photo can be chosen as the cover, otherwise it is the newest one. Pinned ones come first, also when choosing where to move to.
- **Licence GPL-3.0**, because code of Tomato Gallery is reused.
- **Compose, one activity**, no database for photos: Android's index is the source, read again when it changes.
- **Coil** loads pictures, **Telephoto** zooms them in tiles, **Media3** plays videos. Grid pictures come from Android's own thumbnails.
- **Newest stable libraries**, alphas only where nothing else exists.
- **Without that access Android asks before each change** of photos that this app didn't make. "Change without asking" in the menu opens the
  setting that turns that off (Android 12 and up).
- **Without that access moving goes to DCIM and Pictures only**, videos also to Movies: Android lets apps write nowhere else then.
  To or from an SD card a photo is copied, checked and then put in the bin.
- **The editor keeps steps, not pixels**: undo has no limit, and the photo is encoded once. Only turning a JPEG, PNG or WebP
  changes no pixels at all. Above 50 megapixels the result is saved smaller. Ultra HDR and the video of a motion photo are lost
  in the edited photo, so saving a copy comes first. HEIC, AVIF and JPEG XL are saved as a JPEG copy.
- **Sharing without details** makes a copy. JPEG keeps its pixels, others are drawn anew. Videos and GIFs can't be cleaned
  and are left out.
- **Tags** belong to the place and name of a file. They go along when this app moves or renames it, not when another app does.
- **App lock** covers this app and its widget. Other apps still see the photos.
- **Phones with arm64 only.** Old 32 bit phones and emulators on a PC are left out, which keeps the APK small.
- **Text in photos** runs in a process of its own, as in Tomato Gallery, and ends a minute later.

## Only a real phone can show

The tests run without a phone, with drawn photos and a stand-in for Android's media index. They say nothing about:

- The large photo in the viewer, its zoom, and HEIC, AVIF, JPEG XL, Ultra HDR and animated pictures
- Playing and cutting videos, motion photos, 360° photos
- Android's own questions before a change, access to all files, SD cards, app lock, text in photos, smaller JPEGs, print, widget
- Speed and battery

## Left out or not finished

- Stacks and the folder tree, see the table.
- Locked single folders with a password of their own: hidden folders ask for the app lock instead.
- Zooming in while drawing in the editor.
- Removing the location from videos.
- Double tap to skip 10 seconds in videos: a double tap zooms, as with photos.
