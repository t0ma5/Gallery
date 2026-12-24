# Gallery

A flat, dark photo gallery for Android 11 and up. No internet permission, no Google Play services, no ads, no tracking.

In development, there is no release yet. Test builds are on the [Actions](https://github.com/t0ma5/Gallery/actions) page:
open the newest green run and download `Gallery_0.1.<number>` (you have to be signed in to GitHub). They are for phones with arm64.

## How it looks

The real app with drawn photos. The tests make these pictures.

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
    <td align="center"><img src="docs/pictures/editor-crop.png" width="200" alt="Editor: crop"><br><sub>Editor: crop</sub></td>
    <td align="center"><img src="docs/pictures/collage.png" width="200" alt="Collage"><br><sub>Collage</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/pictures/cover.png" width="200" alt="Choosing a folder cover"><br><sub>Choosing a folder cover</sub></td>
    <td align="center"><img src="docs/pictures/folder-info.png" width="200" alt="What folders show"><br><sub>What folders show</sub></td>
    <td align="center"><img src="docs/pictures/folder-list.png" width="200" alt="Folders as a list"><br><sub>Folders as a list</sub></td>
    <td align="center"><img src="docs/pictures/move.png" width="200" alt="Moving to a folder"><br><sub>Moving to a folder</sub></td>
  </tr>
</table>

## What it does

- **Look**: all photos by day, folders as tiles or a list, with pinned ones first and a cover of your choice, favorites, videos, search, sorting, 2 to 8 columns by pinching, fast scrolling, dark and light.
- **Formats**: JPEG, PNG, WebP, GIF, HEIC, AVIF (from Android 12), JPEG XL, Ultra HDR, motion photos, 360° photos, videos.
- **Change**: move and copy to any folder (with access to all files, which is optional), rename, turn, tags, bin with undo. The bin and the favorites are those of Android, so other apps see them too.
- **Edit**: crop, turn, mirror, resize, colors, filters, drawing, text and emoji, with undo without limit.
- **Private**: app lock, hidden folders, sharing without location and camera, removing them from photos.
- **More**: duplicates, collages, cutting videos, saving a picture of a video, text in photos, smaller JPEGs, slideshow, print, widget, shortcuts.

The plan, the choices behind it and what is missing are in [docs/PLAN.md](docs/PLAN.md).

## Licence

[GPL-3.0](LICENSE). Parts of others in it:

- Parts of [Simple Gallery](https://github.com/SimpleMobileTools/Simple-Gallery), by way of [Tomato Gallery](https://github.com/t0ma5/tomato-gallery), GPL-3.0
- The font Montserrat, [SIL Open Font License](docs/OFL.txt)
- [jpegoptim](https://github.com/tjko/jpegoptim), GPL-3.0, and [mozjpeg](https://github.com/mozilla/mozjpeg), [BSD style](app/src/main/cpp/mozjpeg-LICENSE.md)
- The 360° view from [ReFra](https://github.com/IacobIonut01/ReFra), Apache-2.0
- The filters of [AndroidPhotoFilters](https://github.com/zomato/AndroidPhotoFilters), Apache-2.0
- Text recognition with [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR), Apache-2.0
