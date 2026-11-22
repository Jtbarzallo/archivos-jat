package ec.jat.archivos

import android.webkit.MimeTypeMap
import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Tipo { CARPETA, IMAGEN, VIDEO, AUDIO, PDF, TEXTO, HOJA, PRESENTACION, DOCUMENTO, APK, COMPRIMIDO, OTRO }

object Tipos {

    fun porExtension(ext: String): Tipo = when (ext.lowercase(Locale.ROOT)) {
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif" -> Tipo.IMAGEN
        "mp4", "mkv", "avi", "mov", "3gp", "webm", "m4v", "ts", "wmv", "flv" -> Tipo.VIDEO
        "mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "amr", "wma", "mid" -> Tipo.AUDIO
        "pdf" -> Tipo.PDF
        "txt", "csv", "json", "xml", "log", "md", "html", "htm", "m3u", "m3u8" -> Tipo.TEXTO
        "xls", "xlsx", "xlsm", "ods" -> Tipo.HOJA
        "ppt", "pptx", "odp" -> Tipo.PRESENTACION
        "doc", "docx", "odt", "rtf" -> Tipo.DOCUMENTO
        "apk" -> Tipo.APK
        "zip", "rar", "7z", "tar", "gz" -> Tipo.COMPRIMIDO
        else -> Tipo.OTRO
    }

    fun tipo(f: File, esCarpeta: Boolean): Tipo = if (esCarpeta) Tipo.CARPETA else porExtension(f.extension)

    fun emoji(t: Tipo): String = when (t) {
        Tipo.CARPETA -> "📁"
        Tipo.IMAGEN -> "🖼️"
        Tipo.VIDEO -> "🎬"
        Tipo.AUDIO -> "🎵"
        Tipo.PDF -> "📕"
        Tipo.TEXTO -> "📝"
        Tipo.HOJA -> "📊"
        Tipo.PRESENTACION -> "📽️"
        Tipo.DOCUMENTO -> "📄"
        Tipo.APK -> "🤖"
        Tipo.COMPRIMIDO -> "🗜️"
        Tipo.OTRO -> "📃"
    }

    fun nombreTipo(t: Tipo): String = when (t) {
        Tipo.CARPETA -> "Carpeta"
        Tipo.IMAGEN -> "Imagen"
        Tipo.VIDEO -> "Video"
        Tipo.AUDIO -> "Audio"
        Tipo.PDF -> "PDF"
        Tipo.TEXTO -> "Texto"
        Tipo.HOJA -> "Hoja de cálculo"
        Tipo.PRESENTACION -> "Presentación"
        Tipo.DOCUMENTO -> "Documento"
        Tipo.APK -> "Instalador de app (APK)"
        Tipo.COMPRIMIDO -> "Archivo comprimido"
        Tipo.OTRO -> "Archivo"
    }

    fun tieneMiniatura(t: Tipo) = t == Tipo.IMAGEN || t == Tipo.VIDEO || t == Tipo.APK

    fun mime(f: File): String {
        val ext = f.extension.lowercase(Locale.ROOT)
        if (ext == "apk") return "application/vnd.android.package-archive"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
    }

    // ---------- formatos ----------

    fun tamano(b: Long): String {
        if (b < 1024) return "$b B"
        val kb = b / 1024.0
        if (kb < 1024) return String.format(Locale("es", "EC"), "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale("es", "EC"), "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale("es", "EC"), "%.2f GB", gb)
    }

    private val formatoFecha = SimpleDateFormat("d MMM yyyy, HH:mm", Locale("es", "EC"))

    fun fecha(ms: Long): String = synchronized(formatoFecha) { formatoFecha.format(Date(ms)) }

    fun normalizar(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
}
