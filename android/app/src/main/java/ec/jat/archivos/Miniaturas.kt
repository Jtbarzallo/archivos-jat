package ec.jat.archivos

import android.app.Activity
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

/** Miniaturas de fotos, videos e íconos de APK, en segundo plano. */
object Miniaturas {

    private val cache = LruCache<String, Drawable>(200)
    private val pool = Executors.newFixedThreadPool(2)

    fun cargar(a: Activity, f: File, tipo: Tipo, img: ImageView, emoji: TextView) {
        val clave = f.path + "|" + f.lastModified()
        img.tag = clave
        val enCache = cache.get(clave)
        if (enCache != null) {
            mostrar(img, emoji, enCache)
            return
        }
        pool.execute {
            if (img.tag != clave) return@execute
            val d = try { crear(a, f, tipo) } catch (ex: Throwable) { null }
            if (d != null) {
                cache.put(clave, d)
                a.runOnUiThread { if (img.tag == clave) mostrar(img, emoji, d) }
            }
        }
    }

    private fun mostrar(img: ImageView, emoji: TextView, d: Drawable) {
        img.setImageDrawable(d)
        img.visibility = View.VISIBLE
        emoji.visibility = View.GONE
    }

    @Suppress("DEPRECATION")
    private fun crear(a: Activity, f: File, tipo: Tipo): Drawable? {
        return when (tipo) {
            Tipo.IMAGEN -> {
                val o = BitmapFactory.Options()
                o.inJustDecodeBounds = true
                BitmapFactory.decodeFile(f.path, o)
                if (o.outWidth <= 0 || o.outHeight <= 0) return null
                var s = 1
                while (o.outWidth / (s * 2) >= 160 && o.outHeight / (s * 2) >= 160) s *= 2
                val o2 = BitmapFactory.Options()
                o2.inSampleSize = s
                val b = BitmapFactory.decodeFile(f.path, o2) ?: return null
                BitmapDrawable(a.resources, b)
            }
            Tipo.VIDEO -> {
                val b = if (Build.VERSION.SDK_INT >= 29) ThumbnailUtils.createVideoThumbnail(f, Size(192, 192), null)
                else ThumbnailUtils.createVideoThumbnail(f.path, MediaStore.Images.Thumbnails.MINI_KIND)
                if (b == null) null else BitmapDrawable(a.resources, b)
            }
            Tipo.APK -> {
                val pm = a.packageManager
                val info = pm.getPackageArchiveInfo(f.path, 0) ?: return null
                val ai = info.applicationInfo ?: return null
                ai.sourceDir = f.path
                ai.publicSourceDir = f.path
                ai.loadIcon(pm)
            }
            else -> null
        }
    }
}
