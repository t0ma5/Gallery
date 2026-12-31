# Gallery

Minimalist gallery app with privacy in mind, for Android 11+. No internet permission, no Google Play services, no ads, no tracking, no bloatware.

**[Download the newest release](https://github.com/t0ma5/Gallery/releases/latest)**, about 10 MB, for phones with arm64.

## How it looks

The real app with drawn photos.

<table>
  <tr>
    <td align="center"><img src="docs/pictures/folders.png" width="200" alt="Folders, pinned ones first"><br><sub>Folders, pinned ones first</sub></td>
    <td align="center"><img src="docs/pictures/photos.png" width="200" alt="All photos by day"><br><sub>All photos by day</sub></td>
    <td align="center"><img src="docs/pictures/viewer.png" width="200" alt="A photo"><br><sub>A photo</sub></td>
    <td align="center"><img src="docs/pictures/light.png" width="200" alt="Light theme"><br><sub>Light theme</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/pictures/editor-colors.png" width="200" alt="Editor: colors"><br><sub>Editor: colors</sub></td>
    <td align="center"><img src="docs/pictures/editor-filters.png" width="200" alt="Editor: filters"><br><sub>Editor: filters</sub></td>
    <td align="center"><img src="docs/pictures/editor-crop.png" width="200" alt="Editor: crop and straighten"><br><sub>Editor: crop and straighten</sub></td>
    <td align="center"><img src="docs/pictures/collage.png" width="200" alt="Collage"><br><sub>Collage</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/pictures/cover.png" width="200" alt="Choosing a folder cover"><br><sub>Choosing a folder cover</sub></td>
    <td align="center"><img src="docs/pictures/settings.png" width="200" alt="Settings"><br><sub>Settings</sub></td>
    <td align="center"><img src="docs/pictures/folder-list.png" width="200" alt="Folders as a list"><br><sub>Folders as a list</sub></td>
    <td align="center"><img src="docs/pictures/move.png" width="200" alt="Moving to a folder"><br><sub>Moving to a folder</sub></td>
  </tr>
</table>

## What it does

- **Look**: all photos by day, folders as tiles or a list, with pinned ones first and a cover of your choice, favorites, videos, on this day in earlier years, search, sorting, 2 to 8 columns by pinching, fast scrolling, dark and light.
- **Formats**: JPEG, PNG, WebP, GIF, HEIC, AVIF (from Android 12), JPEG XL, Ultra HDR, motion photos, 360° photos, videos.
- **Change**: move and copy, rename one or many with numbers, turn, change the date (typed or from the file name, with undo), tags, bin with undo. The bin and the favorites are those of Android, so other apps see them too. Long jobs show how far they are and can be
  stopped. If Android closes the app while it changes a photo, the photo is put back at the next start.
- **Folders**: rename and move whole folders, new folders inside others, the last used ones first, only the favorites of a folder, folders with a `.nomedia` file,
  folders inside folders if you want them.
- **Edit**: crop, straighten, turn, mirror, resize, colors, sharpen, dark edges, filters, large blocks over faces or numbers, drawing with zoom, text and emoji, with undo without limit. Share the result without saving it.
- **Tidy up**: duplicates, similar photos, two photos next to each other with the same zoom, the largest files, a month gone through photo by photo.
- **Private**: app lock, hidden folders with a lock of their own, sharing without location and camera (always, if you want), removing them from photos and videos.
- **More**: a backup file for tags and settings, repeating videos, long videos that go on where you stopped, collages, cutting videos, saving a picture of a video, smaller JPEGs, slideshow, print, widget, shortcuts.

Access to all files is optional. With it photos go to any folder and Android doesn't ask before each change. Without it they
go to DCIM and Pictures only.

"Check for updates", at the end of the settings, opens the newest release in the browser. The app itself never goes online.

The plan, the choices behind it and what is missing are in [docs/PLAN.md](docs/PLAN.md).

## Licence

[AGPL-3.0](LICENSE). Parts of others in it, which keep their own licences:

- Parts of [Simple Gallery](https://github.com/SimpleMobileTools/Simple-Gallery), by way of [Tomato Gallery](https://github.com/t0ma5/tomato-gallery), [GPL-3.0](docs/GPL-3.0.txt)
- The font Montserrat, [SIL Open Font License](docs/OFL.txt)
- [jpegoptim](https://github.com/tjko/jpegoptim), GPL-3.0, and [mozjpeg](https://github.com/mozilla/mozjpeg), [BSD style](app/src/main/cpp/mozjpeg-LICENSE.md)
- The 360° view from [ReFra](https://github.com/IacobIonut01/ReFra), Apache-2.0
- The filters of [AndroidPhotoFilters](https://github.com/zomato/AndroidPhotoFilters), Apache-2.0
