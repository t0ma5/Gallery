# Plan

Gallery (`gallery.app`) is a new gallery app for Android 11 and up. It has the look of NoteSync and the core features of
[Tomato Gallery](https://github.com/t0ma5/tomato-gallery), which it should replace one day. English only, dark by default.
No internet permission, no Google Play services, no ads, no tracking.

A step is done when its tests are green on GitHub.

**25 December 2026:** all seven steps are written and their tests are green. Later that day: folder tools, `.nomedia` folders,
straightening, first release. 26 December: blocks, sharing always without details, backup file, large files, repeating videos.
28 December: changing dates, similar photos, tidying up, long videos that go on, folders inside folders, a lock for hidden folders. Later that day: undo for dates, many names at once, on this day, sharpening and dark edges. Undo for
dates, many names and sharpening worked on the owner's phone. 31 December: sharing from the editor, comparing photos, a new icon.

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
| Copy text from a photo (OCR) | left out | It was two thirds of the APK |
| 360° panoramas | 7 | |
| Widget, launcher shortcuts | 7 | |
| Folder tree | 7 | A setting, off at first |

## Choices

- **Android 11 and up.** Its bin and its favorites replace the private ones, where Tomato Gallery had many of its bugs.
- **Access to all files** is asked for once and optional (owner, 25 December 2026). With it photos can be moved to any folder but
  the private ones of other apps, and Android no longer asks before each change; the app itself still asks before something
  is deleted for good. Folders with a `.nomedia` file can be shown then ("Folders hidden by apps"), off by default. They are only in the folders, not
  among all photos. Android doesn't know the length of videos in them, so these can't be cut.
  Google Play allows this access only to few kinds of apps, so a release there would need a version without it.
- **Folders are tiles** without space between them, 2 to 5 in a row by pinching, or a list. Name, number of files and size are
  inside the picture, and each can be turned off. A photo can be chosen as the cover, otherwise it is the newest one. Pinned ones come first, also when choosing where to move to.
- **Settings** have a page of their own (owner, 25 December 2026). The menu keeps what is done often: sorting, the bin, hidden
  folders, duplicates, similar photos, large files, tidying up. What is done with a photo or a folder stays in their menus.
- **No look for updates by the app itself**: that needs the internet permission. "Check for updates", under About in the settings, opens the newest release in the browser.
- **Blocks** are nearly as wide as the finger's line and never smaller than a 32nd of the photo, as small ones could be turned
  back into the text under them. They cover the photo, not lines and text put on it. They are part of the saved photo; a copy leaves the original as it was.
- **The backup** is a file that isn't encrypted. Loading adds: tags and hidden folders that are there stay. The app lock isn't in it, and a file never
  turns off "Always share without details".
- **Licence AGPL-3.0** (owner, 25 December 2026). The reused code of Tomato Gallery stays GPL-3.0, which allows being combined with it.
- **Compose, one activity**, no database for photos: Android's index is the source, read again when it changes.
- **Coil** loads pictures, **Telephoto** zooms them in tiles, **Media3** plays videos. Grid pictures come from Android's own thumbnails.
- **Newest stable libraries**, alphas only where nothing else exists.
- **Without that access Android asks before each change** of photos that this app didn't make. "Change without asking" in the settings opens the
  setting that turns that off (Android 12 and up).
- **Without that access moving goes to DCIM and Pictures only**, videos also to Movies: Android lets apps write nowhere else then.
  To or from an SD card a photo is copied, checked and then put in the bin.
- **The editor keeps steps, not pixels**: undo has no limit, and the photo is encoded once. Only turning a JPEG, PNG or WebP
  changes no pixels at all. Above 50 megapixels the result is saved smaller. Ultra HDR and the video of a motion photo are lost
  in the edited photo, so saving a copy comes first. HEIC, AVIF and JPEG XL are saved as a JPEG copy.
- **Sharing without details** makes a copy. JPEG keeps its pixels, others are drawn anew. GIFs can't be cleaned and are left out.
- **Details of videos** are written over inside the file, so nothing moves and picture and sound stay as they are. Tracks with
  what a camera measured (GPS, movement) go as a whole. A video that isn't understood completely is left alone, and sharing
  leaves it out. What is part of the picture stays: a printed place, and notes that some cameras of Sony and Panasonic hide in
  the picture data.
- **Drawing**: one finger draws, two zoom. A line is as thick on the screen as before, so it is finer in the photo when zoomed in.
- **Tags** belong to the place and name of a file. They go along when this app moves or renames it, not when another app does.
  Deleted for good in this app, they are gone too. When Android empties its bin by itself, they stay.
  A photo in the bin and a new one with the same place and name share their tags.
- **The bin** doesn't show what was in hidden folders. That has a bin of its own, in the menu of the hidden folders.
- **Lock hidden folders** is a switch of its own and works without the app lock. They ask each time they are opened, and until then
  their names are not in the list of folders to move to. After a minute in
  the background the app is locked while they are open; closing them there needs no key, as the rest isn't locked. Neither lock is in the backup.
- **The date** is written into the file, as Android reads it from there: EXIF with the distance to Greenwich, or the time in the header of a
  video. A name with only a day gives noon, and changes nothing when the day is right already. One with a time
  changes nothing when only the time zone differs. Not offered in folders with a `.nomedia` file, where Android reads no dates. Pixel phones name files by the time of Greenwich.
- **Old dates** are noted before a photo is touched, in a file for each of the last 20 changes. One only comes back while the photo still has
  the date it was given then. A photo that had no date of its own gets the one it was shown at, as Android would show today otherwise.
  When its date came without a time zone, the one Android had guessed is written with it, for the same reason.
- **Changed photos stay on their day.** A photo without a whole date in it, such as a screenshot, is shown by the time of its file. So turning,
  editing and making it smaller write the day it was shown at into it, and a copy gets the time of the old file. One that has a date but no
  time zone gets the zone. If Android had shown it by the time of its file until then, it moves to the date inside. Not when details are
  removed: what was asked to be private gets nothing new, so such a photo goes to today.
- **Many names at once** are a word and a number, the oldest photo first. When another photo in the folder has one of the names, the numbers go on after the highest.
- **On this day** shows only earlier years. Photos of a 29 February are there on the 28th when the year has no 29th.
- **Sharpening** and the filters keep no colors beyond sRGB, so very strong ones of newer phones get a little weaker. Sharpening works on the brightness only and reaches further in a large photo, so the saved one looks like the one in the editor. The dark
  edges belong to the cropped photo and lie under lines and text.
- **Sharing from the editor** makes a copy in the app's own cache. Copies older than an hour are removed at the next share or start. The place
  is never in it: Android hides it from most apps when they get the photo itself, but it can't do that here. Camera and date go by the setting. What is under blocks is never in it, not even as a small picture.
- **Comparing** shows the same part of two photos, not the same pixels, so photos of other sizes fit too. One above the other, or side by
  side when the phone is held sideways. Photos of more than 4096 pixels on a side (12 megapixels) are made smaller, as two whole ones may not
  fit into memory. So the finest details of two photos of 50 megapixels can't be told apart there.
- **The icon** has the mountains exactly in the middle. The sun doesn't count.
- **Similar photos** are compared by their small pictures from Android, averaged to 9 x 9 fields. Shots within 30 seconds may differ more.
  Plain pictures such as white pages are left out, and so are videos. Nothing is chosen for the user, and one of each group stays.
- **Tidy up** puts photos in the bin all at once at the end, so Android asks one time only. What was decided is kept until the month is
  finished, so it can go on another day. A month that is done shows only new photos later.
- **Long videos** (over 5 minutes) go on where they were stopped, but not in the first 10 and the last 15 seconds. The last 200 are remembered.
- **Folders inside folders** is a setting, off at first (owner, 28 December 2026). A folder that only holds one other folder is skipped. The photos of a
  folder that also has folders in it are in "In ...". Pinned ones come first among those beside them. Hidden folders stay a plain list.
- **App lock** covers this app and its widget. Other apps still see the photos.
- **Phones with arm64 only.** Old 32 bit phones and emulators on a PC are left out, which keeps the APK small. Only the emulator tests build one for a PC (`-Pemulator`).
- **Whole folders** are renamed and moved at once with access to all files, with everything in them. Without it only the photos
  and videos move, one after the other; other files stay in the old folder, and a folder of that name that this app can't see is
  joined. The folders Android makes itself and those below `Android/` can't be changed. An empty folder isn't shown, so a new
  one is made while moving or copying photos.
- **Straightening** goes up to 15 degrees and enlarges the photo until no corner is empty. The saved photo is that much smaller.

## Only a real phone can show

Most tests run without a phone, with drawn photos and a stand-in for Android's media index. A few more run on Android 11 and 17 in an
emulator on GitHub (`app/src/androidTest`): dates, names, moving, copying, the bin, editing, and Android's question before a change. They are
slow, so only when the workflow is started by hand, and a release waits for them. When the emulator itself fails: "Re-run failed jobs".
They say nothing about:

- The large photo in the viewer, its zoom, and HEIC, AVIF, JPEG XL, Ultra HDR and animated pictures
- Playing, cutting and cleaning videos, motion photos, 360° photos
- SD cards, app lock, smaller JPEGs, print, widget
- Speed and battery

## Left out or not finished

- Dates can't be changed in GIF, HEIC, AVIF and JPEG XL files, nor in videos other than MP4, MOV and 3GP, and not to a day before 1970:
  Android's index has none.
- Details can't be taken out of GIF, HEIC, AVIF and JPEG XL files themselves, nor out of videos other than MP4, MOV and 3GP.
- Putting back a photo that was cut off: not when the app may not see locations and only turns a photo or removes its location, and
  not when Android gives the photo a new number, as it may after an SD card was taken out.
