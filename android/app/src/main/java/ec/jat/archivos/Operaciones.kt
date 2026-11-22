package ec.jat.archivos

import android.content.Context
import android.provider.MediaStore
import java.io.File
import java.io.IOException

object Operaciones {

    class Cancelado : Exception("Cancelado")

    /** Devuelve un nombre que no exista en la carpeta: "foto.jpg", "foto (1).jpg", ... */
    fun nombreLibre(dir: File, nombre: String): File {
        var f = File(dir, nombre)
        if (!f.exists()) return f
        val punto = nombre.lastIndexOf('.')
        val esCarpeta = f.isDirectory
        val base = if (punto > 0 && !esCarpeta) nombre.substring(0, punto) else nombre
        val ext = if (punto > 0 && !esCarpeta) nombre.substring(punto) else ""
        var i = 1
        while (true) {
            f = File(dir, "$base ($i)$ext")
            if (!f.exists()) return f
            i++
        }
    }

    fun dentroDe(hijo: File, padre: File): Boolean {
        val h = try { hijo.canonicalPath } catch (ex: Exception) { hijo.absolutePath }
        val p = try { padre.canonicalPath } catch (ex: Exception) { padre.absolutePath }
        return h == p || h.startsWith("$p/")
    }

    fun copiar(origen: File, destinoDir: File, aviso: (String) -> Unit, cancelado: () -> Boolean): File {
        val destino = nombreLibre(destinoDir, origen.name)
        try {
            copiarA(origen, destino, aviso, cancelado)
        } catch (e: Exception) {
            destino.deleteRecursively()
            throw e
        }
        return destino
    }

    private fun copiarA(o: File, d: File, aviso: (String) -> Unit, cancelado: () -> Boolean) {
        if (cancelado()) throw Cancelado()
        if (o.isDirectory) {
            if (!d.isDirectory && !d.mkdirs()) throw IOException("No se pudo crear la carpeta ${d.name}")
            val hijos = o.listFiles() ?: emptyArray()
            for (h in hijos) copiarA(h, File(d, h.name), aviso, cancelado)
        } else {
            aviso(o.name)
            d.parentFile?.mkdirs()
            o.inputStream().use { entrada ->
                d.outputStream().use { salida ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        if (cancelado()) throw Cancelado()
                        val n = entrada.read(buf)
                        if (n < 0) break
                        salida.write(buf, 0, n)
                    }
                }
            }
            d.setLastModified(o.lastModified())
        }
    }

    fun mover(origen: File, destinoDir: File, aviso: (String) -> Unit, cancelado: () -> Boolean): File {
        val destino = nombreLibre(destinoDir, origen.name)
        moverA(origen, destino, aviso, cancelado)
        return destino
    }

    /** Mueve al destino exacto. Si es otra memoria (SD), copia y luego borra el original. */
    fun moverA(origen: File, destino: File, aviso: (String) -> Unit, cancelado: () -> Boolean) {
        destino.parentFile?.mkdirs()
        if (origen.renameTo(destino)) return
        try {
            copiarA(origen, destino, aviso, cancelado)
        } catch (e: Exception) {
            destino.deleteRecursively()
            throw e
        }
        if (!origen.deleteRecursively()) throw IOException("Se copió, pero no se pudo borrar el original de ${origen.name}")
    }

    fun tamano(f: File): Long =
        if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else f.length()

    /** Rutas de todo lo que hay dentro (para avisar a la galería de los cambios). */
    fun rutas(f: File, limite: Int = 1500): List<String> =
        if (f.isDirectory) f.walkTopDown().take(limite).map { it.path }.toList() else listOf(f.path)

    // ---------- búsqueda ----------

    fun buscar(bases: List<File>, texto: String, ocultos: Boolean, limite: Int = 1000): List<File> {
        val q = Tipos.normalizar(texto.trim())
        val out = ArrayList<File>()
        if (q.isEmpty()) return out
        for (b in bases) {
            val secuencia = b.walkTopDown().onEnter { d ->
                d == b || ((ocultos || !d.name.startsWith(".")) &&
                    d.name != "PapeleraJAT" &&
                    !d.path.endsWith("/Android/data") && !d.path.endsWith("/Android/obb"))
            }
            for (f in secuencia) {
                if (f == b) continue
                if (!ocultos && f.name.startsWith(".")) continue
                if (Tipos.normalizar(f.name).contains(q)) out.add(f)
                if (out.size >= limite) break
            }
            if (out.size >= limite) break
        }
        return out.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
    }

    // ---------- categorías (usa el índice de Android, es rápido) ----------

    fun consultar(c: Context, seleccion: String?, args: Array<String>?, orden: String, limite: Int = 3000): List<File> {
        val out = ArrayList<File>()
        val uri = MediaStore.Files.getContentUri("external")
        val proyeccion = arrayOf("_data")
        try {
            c.contentResolver.query(uri, proyeccion, seleccion, args, orden)?.use { cur ->
                while (cur.moveToNext() && out.size < limite) {
                    val ruta = cur.getString(0) ?: continue
                    if (ruta.contains("/PapeleraJAT/")) continue
                    val f = File(ruta)
                    if (f.isFile) out.add(f)
                }
            }
        } catch (ex: Exception) { }
        return out
    }

    private const val DATA = "_data"
    private const val TIPO = "media_type"
    private const val TAM = "_size"
    private const val FECHA = "date_modified"

    private fun porExtensiones(c: Context, exts: List<String>): List<File> {
        val sel = exts.joinToString(" OR ") { "$DATA LIKE ?" }
        val args = exts.map { "%.$it" }.toTypedArray()
        return consultar(c, "($sel)", args, "$FECHA DESC")
    }

    fun imagenes(c: Context) = consultar(c, "$TIPO = ?", arrayOf("1"), "$FECHA DESC")
    fun videos(c: Context) = consultar(c, "$TIPO = ?", arrayOf("3"), "$FECHA DESC")
    fun audios(c: Context) = consultar(c, "$TIPO = ?", arrayOf("2"), "$FECHA DESC")
    fun documentos(c: Context) = porExtensiones(c, listOf("pdf", "doc", "docx", "xls", "xlsx", "xlsm", "ppt", "pptx", "txt", "csv", "odt", "ods", "rtf"))
    fun apks(c: Context) = porExtensiones(c, listOf("apk"))
    fun comprimidos(c: Context) = porExtensiones(c, listOf("zip", "rar", "7z", "tar", "gz"))
    fun grandes(c: Context) = consultar(c, "$TAM > ?", arrayOf((100L * 1024 * 1024).toString()), "$TAM DESC")
    fun recientes(c: Context): List<File> {
        val hace7dias = System.currentTimeMillis() / 1000 - 7 * 24 * 60 * 60
        return consultar(c, "$FECHA > ? AND $TIPO != ?", arrayOf(hace7dias.toString(), "0"), "$FECHA DESC", 1000) +
            consultar(c, "$FECHA > ? AND $TIPO = ? AND ($DATA LIKE ? OR $DATA LIKE ? OR $DATA LIKE ? OR $DATA LIKE ? OR $DATA LIKE ?)",
                arrayOf(hace7dias.toString(), "0", "%.pdf", "%.docx", "%.xlsx", "%.apk", "%.zip"), "$FECHA DESC", 500)
    }
}
