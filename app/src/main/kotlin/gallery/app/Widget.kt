// A photo on the home screen: one of the favorites, or the newest one. It changes about every half hour.
package gallery.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.util.Log
import android.util.Size
import android.view.View
import android.widget.RemoteViews
import gallery.app.data.Photo
import gallery.app.data.isHidden
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val app = context.applicationContext as GalleryApp
        val pending = goAsync()
        app.scope.launch {
            try {
                // Behind the lock there is nothing to see here either
                val photos = if (app.lock.isOn) emptyList() else app.library.load().filterNot { it.isVideo || isHidden(it, app.settings.hidden) }
                val favorites = photos.filter { it.isFavorite }
                for (id in ids) {
                    val photo = favorites.randomOrNull() ?: photos.firstOrNull()
                    manager.updateAppWidget(id, withContext(Dispatchers.IO) { viewsOf(app, photo, id) })
                }
            } finally {
                pending.finish()
            }
        }
    }
}

private fun viewsOf(app: GalleryApp, photo: Photo?, id: Int): RemoteViews {
    val views = RemoteViews(app.packageName, R.layout.widget)
    val image = try {
        photo?.let { app.contentResolver.loadThumbnail(it.uri, Size(640, 640), null) }
    } catch (e: IOException) {
        Log.w("Gallery", "No picture for the widget", e)
        null
    }
    views.setViewVisibility(R.id.widget_text, if (image == null) View.VISIBLE else View.GONE)
    views.setImageViewBitmap(R.id.widget_photo, image)
    views.setContentDescription(R.id.widget_photo, photo?.let { app.getString(R.string.photo_label, it.name) } ?: app.getString(R.string.app_name))
    val open = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (image != null && photo != null) {
        open.putExtra(EXTRA_PHOTO, photo.id)
    }
    views.setOnClickPendingIntent(R.id.widget_photo, PendingIntent.getActivity(app, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    return views
}
