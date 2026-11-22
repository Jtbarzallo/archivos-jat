package ec.jat.archivos;

/**
 * Huella de audio (Chromaprint, algoritmo 2 = el que usa AcoustID).
 * Versión en Java de la librería Chromaprint de Lukáš Lalinský (licencia MIT / LGPL).
 * Se le entregan muestras de audio (16 bits) y devuelve la huella comprimida
 * en texto, lista para enviar a api.acoustid.org.
 */
public final class Huella {

    private static final int FRECUENCIA = 11025;
    private static final int TAM_CUADRO = 4096;
    private static final int AVANCE = TAM_CUADRO / 3;           // 4096 - (4096 - 4096/3)
    private static final int MIN_FREC = 28, MAX_FREC = 3520;
    private static final double[] FILTRO_CROMA = {0.25, 0.75, 1.0, 0.75, 0.25};

    // Clasificadores del algoritmo 2: {tipo, y, alto, ancho, t0, t1, t2}
    private static final double[][] CLASIF = {
        {0, 4, 3, 15, 1.98215, 2.35817, 2.63523},
        {4, 4, 6, 15, -1.03809, -0.651211, -0.282167},
        {1, 0, 4, 16, -0.298702, 0.119262, 0.558497},
        {3, 8, 2, 12, -0.105439, 0.0153946, 0.135898},
        {3, 4, 4, 8, -0.142891, 0.0258736, 0.200632},
        {4, 0, 3, 5, -0.826319, -0.590612, -0.368214},
        {1, 2, 2, 9, -0.557409, -0.233035, 0.0534525},
        {2, 7, 3, 4, -0.0646826, 0.00620476, 0.0784847},
        {2, 6, 2, 16, -0.192387, -0.029699, 0.215855},
        {2, 1, 3, 2, -0.0397818, -0.00568076, 0.0292026},
        {5, 10, 1, 15, -0.53823, -0.369934, -0.190235},
        {3, 6, 2, 10, -0.124877, 0.0296483, 0.139239},
        {2, 1, 1, 14, -0.101475, 0.0225617, 0.231971},
        {3, 5, 6, 4, -0.0799915, -0.00729616, 0.063262},
        {1, 9, 2, 12, -0.272556, 0.019424, 0.302559},
        {3, 4, 2, 14, -0.164292, -0.0321188, 0.0846339},
    };

    // ---------- estado ----------
    private int canales;
    private short[] sobrante = new short[0];
    private int nSobrante = 0;

    // entrada mono antes de cambiar la frecuencia
    private final short[] bufEntrada = new short[32 * 1024];
    private int nEntrada = 0;
    private final short[] bufRemuestreo = new short[32 * 1024];
    private Remuestreo remuestreo;

    // cuadros para la FFT
    private final short[] bufCuadro = new short[TAM_CUADRO * 2];
    private int ini = 0, fin = 0;
    private final double[] ventana = new double[TAM_CUADRO];
    private final double[] re = new double[TAM_CUADRO], im = new double[TAM_CUADRO];
    private final double[] espectro = new double[TAM_CUADRO / 2 + 1];

    // croma
    private final int minIdx, maxIdx;
    private final int[] nota = new int[TAM_CUADRO];
    private final double[] croma = new double[12];
    private final double[][] filtroBuf = new double[8][12];
    private int filtroPos = 0, filtroTam = 1;
    private final double[] filtrado = new double[12];

    // imagen integral (256 filas)
    private static final int FILAS = 257;
    private final double[] imagen = new double[FILAS * 12];
    private int numFilas = 0;
    private final int anchoMax;
    private int[] huella = new int[1024];
    private int nHuella = 0;

    public Huella(int frecuencia, int canales) {
        if (canales <= 0) throw new IllegalArgumentException("Sin canales de audio");
        if (frecuencia <= 1000) throw new IllegalArgumentException("Frecuencia muy baja: " + frecuencia);
        this.canales = canales;
        if (frecuencia != FRECUENCIA) remuestreo = new Remuestreo(FRECUENCIA, frecuencia, 16, 8, 0.8);
        for (int i = 0; i < TAM_CUADRO; i++)
            ventana[i] = (1.0 / 32767.0) * (0.54 - 0.46 * Math.cos(i * 2.0 * Math.PI / (TAM_CUADRO - 1)));
        minIdx = Math.max(1, frecAIndice(MIN_FREC));
        maxIdx = Math.min(TAM_CUADRO / 2, frecAIndice(MAX_FREC));
        double base = 440.0 / 16.0;
        for (int i = minIdx; i < maxIdx; i++) {
            double f = (double) i * FRECUENCIA / TAM_CUADRO;
            double oct = Math.log(f / base) / Math.log(2.0);
            double n = 12 * (oct - Math.floor(oct));
            nota[i] = (int) n;
        }
        int a = 0;
        for (double[] c : CLASIF) a = Math.max(a, (int) c[3]);
        anchoMax = a;
    }

    private static int frecAIndice(double f) {
        double x = TAM_CUADRO * f / FRECUENCIA;
        return (int) (x >= 0 ? Math.floor(x + 0.5) : Math.ceil(x - 0.5));
    }

    /** Muestras intercaladas (L R L R ...), longitud = muestras * canales. */
    public void agregar(short[] datos, int largo) {
        int pos = 0;
        if (nSobrante > 0) {
            while (largo > 0 && nSobrante < canales) {
                sobrante[nSobrante++] = datos[pos++];
                largo--;
            }
            if (nSobrante < canales) return;
            alineado(sobrante, 0, canales);
            nSobrante = 0;
        }
        int resto = largo % canales;
        alineado(datos, pos, largo - resto);
        if (resto > 0) {
            if (sobrante.length < canales) sobrante = new short[canales];
            System.arraycopy(datos, pos + largo - resto, sobrante, 0, resto);
            nSobrante = resto;
        }
    }

    private void alineado(short[] d, int pos, int largo) {
        int muestras = largo / canales;
        while (muestras > 0) {
            int n = Math.min(muestras, bufEntrada.length - nEntrada);
            for (int k = 0; k < n; k++) {
                if (canales == 1) bufEntrada[nEntrada + k] = d[pos];
                else if (canales == 2) bufEntrada[nEntrada + k] = (short) ((d[pos] + d[pos + 1]) / 2);
                else {
                    int s = 0;
                    for (int c = 0; c < canales; c++) s += d[pos + c];
                    bufEntrada[nEntrada + k] = (short) (s / canales);
                }
                pos += canales;
            }
            nEntrada += n;
            muestras -= n;
            if (nEntrada == bufEntrada.length) {
                remuestrear();
                if (nEntrada == bufEntrada.length) return;
            }
        }
    }

    private void remuestrear() {
        if (remuestreo != null) {
            int[] consumido = new int[1];
            int largo = remuestreo.procesar(bufRemuestreo, bufEntrada, consumido, nEntrada, bufRemuestreo.length);
            if (largo > bufRemuestreo.length) largo = bufRemuestreo.length;
            cuadros(bufRemuestreo, largo);
            int quedan = nEntrada - consumido[0];
            if (quedan > 0) System.arraycopy(bufEntrada, consumido[0], bufEntrada, 0, quedan);
            else quedan = 0;
            nEntrada = quedan;
        } else {
            cuadros(bufEntrada, nEntrada);
            nEntrada = 0;
        }
    }

    /** Termina y devuelve la huella comprimida en texto. */
    public String terminar() {
        if (nEntrada > 0) remuestrear();
        return comprimir(crudo());
    }

    public int[] crudo() {
        int[] r = new int[nHuella];
        System.arraycopy(huella, 0, r, 0, nHuella);
        return r;
    }

    // ---------- cortar en cuadros (igual que AudioSlicer) ----------
    private void cuadros(short[] d, int largo) {
        int b = 0, tam = largo;
        int enBuf = fin - ini;
        while (enBuf > 0 && enBuf + tam >= TAM_CUADRO) {
            int k = 0;
            for (int i = ini; i < fin; i++) re[k] = bufCuadro[i] * ventana[k++];
            for (int i = 0; k < TAM_CUADRO; i++) re[k] = d[b + i] * ventana[k++];
            fft();
            if (enBuf >= AVANCE) {
                ini += AVANCE;
                enBuf -= AVANCE;
                if (enBuf + (bufCuadro.length - fin) < TAM_CUADRO) {
                    System.arraycopy(bufCuadro, ini, bufCuadro, 0, enBuf);
                    ini = 0;
                    fin = enBuf;
                }
            } else {
                ini = fin = 0;
                b += AVANCE - enBuf;
                tam -= AVANCE - enBuf;
                enBuf = 0;
            }
        }
        if (enBuf == 0) {
            while (tam >= TAM_CUADRO) {
                for (int k = 0; k < TAM_CUADRO; k++) re[k] = d[b + k] * ventana[k];
                fft();
                b += AVANCE;
                tam -= AVANCE;
            }
        }
        System.arraycopy(d, b, bufCuadro, fin, tam);
        fin += tam;
    }

    // ---------- FFT de 4096 puntos ----------
    private void fft() {
        int n = TAM_CUADRO;
        java.util.Arrays.fill(im, 0.0);
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) {
                double t = re[i]; re[i] = re[j]; re[j] = t;
            }
        }
        for (int len = 2; len <= n; len <<= 1) {
            double ang = -2 * Math.PI / len;
            double wr = Math.cos(ang), wi = Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                double cr = 1, ci = 0;
                for (int k = 0; k < len / 2; k++) {
                    int a = i + k, bb = i + k + len / 2;
                    double xr = re[bb] * cr - im[bb] * ci;
                    double xi = re[bb] * ci + im[bb] * cr;
                    re[bb] = re[a] - xr; im[bb] = im[a] - xi;
                    re[a] += xr; im[a] += xi;
                    double t = cr * wr - ci * wi;
                    ci = cr * wi + ci * wr;
                    cr = t;
                }
            }
        }
        for (int i = 0; i <= n / 2; i++) espectro[i] = re[i] * re[i] + im[i] * im[i];
        cromagrama();
    }

    // ---------- croma, filtro y normalización ----------
    private void cromagrama() {
        java.util.Arrays.fill(croma, 0.0);
        for (int i = minIdx; i < maxIdx; i++) croma[nota[i]] += espectro[i];
        System.arraycopy(croma, 0, filtroBuf[filtroPos], 0, 12);
        filtroPos = (filtroPos + 1) % 8;
        int largo = FILTRO_CROMA.length;
        if (filtroTam >= largo) {
            int off = (filtroPos + 8 - largo) % 8;
            java.util.Arrays.fill(filtrado, 0.0);
            for (int i = 0; i < 12; i++)
                for (int j = 0; j < largo; j++)
                    filtrado[i] += filtroBuf[(off + j) % 8][i] * FILTRO_CROMA[j];
            double s = 0;
            for (double v : filtrado) s += v * v;
            double norma = s > 0 ? Math.sqrt(s) : 0;
            if (norma < 0.01) java.util.Arrays.fill(filtrado, 0.0);
            else for (int i = 0; i < 12; i++) filtrado[i] /= norma;
            fila(filtrado);
        } else {
            filtroTam++;
        }
    }

    // ---------- imagen integral y sub-huellas ----------
    private void fila(double[] f) {
        int actual = (numFilas % FILAS) * 12;
        double acum = 0;
        for (int c = 0; c < 12; c++) {
            acum += f[c];
            imagen[actual + c] = acum;
        }
        if (numFilas > 0) {
            int previa = ((numFilas - 1) % FILAS) * 12;
            for (int c = 0; c < 12; c++) imagen[actual + c] += imagen[previa + c];
        }
        numFilas++;
        if (numFilas >= anchoMax) {
            int x = numFilas - anchoMax;
            int bits = 0;
            for (double[] cl : CLASIF) {
                double v = aplicar((int) cl[0], x, (int) cl[1], (int) cl[3], (int) cl[2]);
                int q;
                if (v < cl[5]) q = v < cl[4] ? 0 : 1;
                else q = v < cl[6] ? 2 : 3;
                bits = (bits << 2) | GRAY[q];
            }
            if (nHuella == huella.length) huella = java.util.Arrays.copyOf(huella, nHuella * 2);
            huella[nHuella++] = bits;
        }
    }

    private static final int[] GRAY = {0, 1, 3, 2};

    private double area(int r1, int c1, int r2, int c2) {
        if (r1 == r2 || c1 == c2) return 0.0;
        if (r1 == 0) {
            int f = ((r2 - 1) % FILAS) * 12;
            return c1 == 0 ? imagen[f + c2 - 1] : imagen[f + c2 - 1] - imagen[f + c1 - 1];
        }
        int f1 = ((r1 - 1) % FILAS) * 12, f2 = ((r2 - 1) % FILAS) * 12;
        if (c1 == 0) return imagen[f2 + c2 - 1] - imagen[f1 + c2 - 1];
        return imagen[f2 + c2 - 1] - imagen[f1 + c2 - 1] - imagen[f2 + c1 - 1] + imagen[f1 + c1 - 1];
    }

    private static double resta(double a, double b) {
        return Math.log((1.0 + a) / (1.0 + b));
    }

    private double aplicar(int tipo, int x, int y, int w, int h) {
        double a, b;
        switch (tipo) {
            case 0:
                return resta(area(x, y, x + w, y + h), 0);
            case 1: {
                int h2 = h / 2;
                a = area(x, y + h2, x + w, y + h);
                b = area(x, y, x + w, y + h2);
                return resta(a, b);
            }
            case 2: {
                int w2 = w / 2;
                a = area(x + w2, y, x + w, y + h);
                b = area(x, y, x + w2, y + h);
                return resta(a, b);
            }
            case 3: {
                int w2 = w / 2, h2 = h / 2;
                a = area(x, y + h2, x + w2, y + h) + area(x + w2, y, x + w, y + h2);
                b = area(x, y, x + w2, y + h2) + area(x + w2, y + h2, x + w, y + h);
                return resta(a, b);
            }
            case 4: {
                int h3 = h / 3;
                a = area(x, y + h3, x + w, y + 2 * h3);
                b = area(x, y, x + w, y + h3) + area(x, y + 2 * h3, x + w, y + h);
                return resta(a, b);
            }
            case 5: {
                int w3 = w / 3;
                a = area(x + w3, y, x + 2 * w3, y + h);
                b = area(x, y, x + w3, y + h) + area(x + 2 * w3, y, x + w, y + h);
                return resta(a, b);
            }
        }
        return 0.0;
    }

    // ---------- compresión + base64 ----------
    public static String comprimir(int[] d) {
        java.io.ByteArrayOutputStream normales = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream excepcion = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < d.length; i++) {
            int x = i == 0 ? d[0] : d[i] ^ d[i - 1];
            int bit = 1, ultimo = 0;
            while (x != 0) {
                if ((x & 1) != 0) {
                    int v = bit - ultimo;
                    if (v >= 7) {
                        normales.write(7);
                        excepcion.write(v - 7);
                    } else normales.write(v);
                    ultimo = bit;
                }
                x >>>= 1;
                bit++;
            }
            normales.write(0);
        }
        byte[] n = normales.toByteArray(), e = excepcion.toByteArray();
        int size = d.length;
        byte[] salida = new byte[4 + (n.length * 3 + 7) / 8 + (e.length * 5 + 7) / 8];
        salida[0] = 1; // algoritmo 2 (TEST2 = 1)
        salida[1] = (byte) ((size >> 16) & 255);
        salida[2] = (byte) ((size >> 8) & 255);
        salida[3] = (byte) (size & 255);
        int p = empacar(n, 3, salida, 4);
        empacar(e, 5, salida, p);
        return base64(salida);
    }

    /** Empaqueta valores de 'bits' bits seguidos, el bit menos significativo primero. */
    private static int empacar(byte[] v, int bits, byte[] out, int pos) {
        int acum = 0, nb = 0;
        for (byte b : v) {
            acum |= (b & ((1 << bits) - 1)) << nb;
            nb += bits;
            while (nb >= 8) {
                out[pos++] = (byte) (acum & 255);
                acum >>>= 8;
                nb -= 8;
            }
        }
        if (nb > 0) out[pos++] = (byte) (acum & 255);
        return pos;
    }

    private static final char[] B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

    private static String base64(byte[] s) {
        StringBuilder sb = new StringBuilder();
        int i = 0, n = s.length;
        while (n - i >= 3) {
            int s0 = s[i] & 255, s1 = s[i + 1] & 255, s2 = s[i + 2] & 255;
            sb.append(B64[(s0 >> 2) & 63]).append(B64[((s0 << 4) | (s1 >> 4)) & 63])
              .append(B64[((s1 << 2) | (s2 >> 6)) & 63]).append(B64[s2 & 63]);
            i += 3;
        }
        if (n - i == 2) {
            int s0 = s[i] & 255, s1 = s[i + 1] & 255;
            sb.append(B64[(s0 >> 2) & 63]).append(B64[((s0 << 4) | (s1 >> 4)) & 63]).append(B64[(s1 << 2) & 63]);
        } else if (n - i == 1) {
            int s0 = s[i] & 255;
            sb.append(B64[(s0 >> 2) & 63]).append(B64[(s0 << 4) & 63]);
        }
        return sb.toString();
    }

    // ---------- cambio de frecuencia (igual que el de Chromaprint) ----------
    static final class Remuestreo {
        private final short[] banco;
        private final int largoFiltro, faseShift, faseMask, srcIncr;
        private int dstIncr, index, frac;

        Remuestreo(int salida, int entrada, int tamFiltro, int faseShift, double corte) {
            double factor = Math.min(salida * corte / entrada, 1.0);
            int fases = 1 << faseShift;
            this.faseShift = faseShift;
            this.faseMask = fases - 1;
            largoFiltro = Math.max((int) Math.ceil(tamFiltro / factor), 1);
            banco = new short[largoFiltro * (fases + 1)];
            construir(banco, factor, largoFiltro, fases, 1 << 15, 9);
            System.arraycopy(banco, 0, banco, largoFiltro * fases + 1, largoFiltro - 1);
            banco[largoFiltro * fases] = banco[largoFiltro - 1];
            srcIncr = salida;
            dstIncr = entrada * fases;
            index = -fases * ((largoFiltro - 1) / 2);
        }

        private static double bessel(double x) {
            double v = 1, last = 0, t = 1;
            x = x * x / 4;
            for (int i = 1; v != last; i++) {
                last = v;
                t *= x / ((double) i * i);
                v += t;
            }
            return v;
        }

        private static void construir(short[] filtro, double factor, int taps, int fases, int escala, int tipo) {
            double[] tab = new double[taps];
            int centro = (taps - 1) / 2;
            if (factor > 1.0) factor = 1.0;
            for (int ph = 0; ph < fases; ph++) {
                double norma = 0;
                for (int i = 0; i < taps; i++) {
                    double x = Math.PI * ((double) (i - centro) - (double) ph / fases) * factor;
                    double y = x == 0 ? 1.0 : Math.sin(x) / x;
                    double w = 2.0 * x / (factor * taps * Math.PI);
                    y *= bessel(tipo * Math.sqrt(Math.max(1 - w * w, 0)));
                    tab[i] = y;
                    norma += y;
                }
                for (int i = 0; i < taps; i++) {
                    float f = (float) (tab[i] * escala / norma);
                    long r = (long) Math.rint(f);
                    if (r > Short.MAX_VALUE) r = Short.MAX_VALUE;
                    if (r < Short.MIN_VALUE) r = Short.MIN_VALUE;
                    filtro[ph * taps + i] = (short) r;
                }
            }
        }

        int procesar(short[] dst, short[] src, int[] consumido, int srcSize, int dstSize) {
            int idx = index, fr = frac;
            int incrFrac = dstIncr % srcIncr;
            int incr = dstIncr / srcIncr;
            int d;
            for (d = 0; d < dstSize; d++) {
                int f = largoFiltro * (idx & faseMask);
                int si = idx >> faseShift;
                int val = 0;
                if (si < 0) {
                    for (int i = 0; i < largoFiltro; i++) val += src[Math.abs(si + i) % srcSize] * banco[f + i];
                } else if (si + largoFiltro > srcSize) {
                    break;
                } else {
                    for (int i = 0; i < largoFiltro; i++) val += src[si + i] * banco[f + i];
                }
                val = (val + (1 << 14)) >> 15;
                dst[d] = (val + 32768) > 65535 || (val + 32768) < 0 ? (short) ((val >> 31) ^ 32767) : (short) val;
                fr += incrFrac;
                idx += incr;
                if (fr >= srcIncr) {
                    fr -= srcIncr;
                    idx++;
                }
            }
            consumido[0] = Math.max(idx, 0) >> faseShift;
            if (idx >= 0) idx &= faseMask;
            frac = fr;
            index = idx;
            dstIncr = incrFrac + srcIncr * incr;
            return d;
        }
    }
}
