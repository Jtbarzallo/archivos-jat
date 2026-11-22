package ec.jat.archivos

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteOrder
import java.util.Locale

/**
 * Reconocer canciones y proponer su nombre real "Artista - Título.mp3".
 * 1) Primero mira el título y artista guardados dentro del archivo (no usa internet).
 * 2) Si no los tiene, escucha hasta 2 minutos, saca la huella del sonido
 *    y la consulta en AcoustID (servicio gratuito, base de MusicBrainz).
 */
object Reconocer {

    class Propuesta(
        val archivo: File,
        val nuevoNombre: String,
        val deDonde: String   // "datos del archivo" o "por el sonido"
    )

    class Resultado(val propuestas: List<Propuesta>, val sinReconocer: List<File>, val yaBien: Int, val avisoError: String?)

    // ---------- 1) datos guardados dentro del archivo ----------

    private fun etiquetas(f: File): Pair<String?, String?> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            val t = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
            val a = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.trim()
            Pair(a?.takeIf { util(it) }, t?.takeIf { util(it) })
        } catch (ex: Exception) {
            Pair(null, null)
        } finally {
            try { r.release() } catch (ex: Exception) { }
        }
    }

    /** Descarta textos que no dicen nada: vacíos, solo números, "Unknown", "Pista 1", códigos largos. */
    private fun util(s: String): Boolean {
        val t = s.trim()
        if (t.length < 2) return false
        val n = Tipos.normalizar(t)
        if (n in setOf("unknown", "desconocido", "<unknown>", "unknown artist", "artista desconocido", "various artists")) return false
        if (Regex("^(track|pista|audio)\\s*\\d+$").matches(n)) return false
        if (!t.any { it.isLetter() }) return false
        if (Regex("[0-9a-f_\\-]{16,}").containsMatchIn(n) && !n.contains(' ')) return false
        return true
    }

    // ---------- 2) huella del sonido ----------

    /** Devuelve (huella, duración en segundos). */
    fun huella(f: File, cancelado: () -> Boolean): Pair<String, Int> {
        val ex = MediaExtractor()
        ex.setDataSource(f.path)
        var pista = -1
        var formato: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val fm = ex.getTrackFormat(i)
            if ((fm.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) {
                pista = i; formato = fm; break
            }
        }
        if (pista < 0 || formato == null) {
            ex.release()
            throw Exception("No tiene audio")
        }
        ex.selectTrack(pista)
        val duracionUs = if (formato.containsKey(MediaFormat.KEY_DURATION)) formato.getLong(MediaFormat.KEY_DURATION) else 0L
        val codec = MediaCodec.createDecoderByType(formato.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(formato, null, null, 0)
        codec.start()

        var frecuencia = formato.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var canales = formato.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var flotante = false
        var h: Huella? = null
        var muestras = 0L
        var finEntrada = false
        var finSalida = false
        val info = MediaCodec.BufferInfo()
        var buf = ShortArray(0)
        try {
            while (!finSalida) {
                if (cancelado()) throw Operaciones.Cancelado()
                if (!finEntrada) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val b = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(b, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            finEntrada = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    frecuencia = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    canales = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    flotante = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    if (info.size > 0) {
                        if (h == null) h = Huella(frecuencia, canales)
                        val ob = codec.getOutputBuffer(o)!!
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        ob.order(ByteOrder.nativeOrder())
                        val n: Int
                        if (flotante) {
                            val fb = ob.asFloatBuffer()
                            n = fb.remaining()
                            if (buf.size < n) buf = ShortArray(n)
                            for (k in 0 until n) {
                                val v = (fb.get() * 32767f).toInt().coerceIn(-32768, 32767)
                                buf[k] = v.toShort()
                            }
                        } else {
                            val sb = ob.asShortBuffer()
                            n = sb.remaining()
                            if (buf.size < n) buf = ShortArray(n)
                            sb.get(buf, 0, n)
                        }
                        // máximo 120 segundos, igual que el programa oficial fpcalc
                        val limite = 120L * frecuencia * canales
                        val usar = minOf(n.toLong(), limite - muestras).toInt()
                        if (usar > 0) h.agregar(buf, usar)
                        muestras += n
                        if (muestras >= limite) finSalida = true
                    }
                    codec.releaseOutputBuffer(o, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) finSalida = true
                }
            }
        } finally {
            try { codec.stop() } catch (e: Exception) { }
            try { codec.release() } catch (e: Exception) { }
            ex.release()
        }
        if (h == null || muestras < 10L * frecuencia * canales) throw Exception("Muy corta para reconocerla")
        var segundos = (duracionUs / 1_000_000L).toInt()
        if (segundos <= 0) segundos = (muestras / (frecuencia.toLong() * canales)).toInt()
        return Pair(h.terminar(), segundos)
    }

    class ErrorServicio(msg: String) : Exception(msg)

    /** Consulta AcoustID. Devuelve (artista, título) o null si no la encontró. */
    fun consultar(clave: String, huella: String, duracion: Int): Pair<String, String>? {
        val cuerpo = "client=" + URLEncoder.encode(clave, "UTF-8") +
            "&format=json&meta=recordings&duration=$duracion" +
            "&fingerprint=" + URLEncoder.encode(huella, "UTF-8")
        val con = URL("https://api.acoustid.org/v2/lookup").openConnection() as HttpURLConnection
        val texto: String
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 15_000
            con.readTimeout = 20_000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            con.setRequestProperty("User-Agent", "ArchivosJAT/1.0")
            con.outputStream.use { it.write(cuerpo.toByteArray()) }
            val st = if (con.responseCode in 200..299) con.inputStream else con.errorStream
            texto = st?.bufferedReader()?.readText() ?: ""
        } catch (e: java.io.IOException) {
            throw ErrorServicio("No hay conexión a internet o AcoustID no responde.")
        } finally {
            con.disconnect()
        }
        val o = try { JSONObject(texto) } catch (e: Exception) { throw ErrorServicio("AcoustID respondió algo raro.") }
        if (o.optString("status") != "ok") {
            val err = o.optJSONObject("error")
            val cod = err?.optInt("code") ?: 0
            val msg = err?.optString("message") ?: ""
            throw ErrorServicio(
                if (cod == 4 || msg.contains("api key", true)) "La clave de AcoustID no es válida. Revísela en ⋮ → 🔑 Clave de AcoustID."
                else "AcoustID dio un error: $msg"
            )
        }
        val resultados = o.optJSONArray("results") ?: return null
        var mejor: Pair<String, String>? = null
        var mejorPuntaje = 0.5
        for (i in 0 until resultados.length()) {
            val r = resultados.getJSONObject(i)
            val puntaje = r.optDouble("score", 0.0)
            if (puntaje < mejorPuntaje) continue
            val grabaciones = r.optJSONArray("recordings") ?: continue
            for (j in 0 until grabaciones.length()) {
                val g = grabaciones.getJSONObject(j)
                val titulo = g.optString("title").trim()
                val artista = artistas(g.optJSONArray("artists"))
                if (titulo.isNotEmpty() && artista.isNotEmpty()) {
                    mejor = Pair(artista, titulo)
                    mejorPuntaje = puntaje
                    break
                }
            }
        }
        return mejor
    }

    private fun artistas(a: JSONArray?): String {
        if (a == null) return ""
        val sb = StringBuilder()
        for (i in 0 until a.length()) {
            val x = a.getJSONObject(i)
            sb.append(x.optString("name"))
            if (i < a.length() - 1) sb.append(x.optString("joinphrase").ifEmpty { ", " })
        }
        return sb.toString().trim()
    }

    // ---------- nombre de archivo ----------

    fun limpiar(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|]"), "-").replace(Regex("\\s+"), " ").trim().trim('.').take(110).trim()

    fun nombre(artista: String?, titulo: String, ext: String): String {
        val base = if (artista.isNullOrBlank()) limpiar(titulo) else limpiar(artista) + " - " + limpiar(titulo)
        return if (ext.isEmpty()) base else "$base.${ext.lowercase(Locale.ROOT)}"
    }

    /**
     * Revisa una lista de canciones y arma las propuestas de nombre.
     * No cambia nada: solo propone. El cambio lo confirma Jorge.
     */
    fun revisar(
        c: Context,
        archivos: List<File>,
        aviso: (String) -> Unit,
        cancelado: () -> Boolean
    ): Resultado {
        val propuestas = ArrayList<Propuesta>()
        val sin = ArrayList<File>()
        var yaBien = 0
        var errorServicio: String? = null
        val clave = Datos.claveAcoustid(c)
        if (clave.isEmpty()) errorServicio = "Falta la clave de AcoustID para reconocer por el sonido. Péguela en ⋮ → 🔑 Clave de AcoustID."
        val usados = HashSet<String>()
        var ultimaConsulta = 0L
        for ((i, f) in archivos.withIndex()) {
            if (cancelado()) break
            aviso("${i + 1} de ${archivos.size}: ${f.name}")
            var (artista, titulo) = etiquetas(f)
            var deDonde = "datos del archivo"
            if (titulo == null || artista == null) {
                if (errorServicio == null) {
                    try {
                        aviso("${i + 1} de ${archivos.size}: escuchando ${f.name}")
                        val (fp, dur) = huella(f, cancelado)
                        val espera = 400 - (System.currentTimeMillis() - ultimaConsulta)
                        if (espera > 0) Thread.sleep(espera)   // AcoustID permite 3 consultas por segundo
                        ultimaConsulta = System.currentTimeMillis()
                        consultar(clave, fp, dur)?.let {
                            artista = it.first; titulo = it.second; deDonde = "por el sonido"
                        }
                    } catch (e: Operaciones.Cancelado) {
                        break
                    } catch (e: ErrorServicio) {
                        errorServicio = e.message
                    } catch (e: Exception) { }
                }
            }
            val t = titulo
            if (t == null) {
                sin.add(f)
                continue
            }
            var nuevo = nombre(artista, t, f.extension)
            if (Tipos.normalizar(nuevo) == Tipos.normalizar(f.name)) {
                yaBien++
                continue
            }
            // si ya existe un archivo con ese nombre, agrega (1), (2)...
            val dir = f.parentFile ?: continue
            var k = 1
            val baseSinExt = nuevo.substringBeforeLast('.', nuevo)
            val ext = if (nuevo.contains('.')) "." + nuevo.substringAfterLast('.') else ""
            while (File(dir, nuevo).exists() || usados.contains(File(dir, nuevo).path)) {
                nuevo = "$baseSinExt ($k)$ext"
                k++
            }
            usados.add(File(dir, nuevo).path)
            propuestas.add(Propuesta(f, nuevo, deDonde))
        }
        return Resultado(propuestas, sin, yaBien, errorServicio)
    }

    fun esAudio(f: File) = f.isFile && Tipos.porExtension(f.extension) == Tipo.AUDIO
}
