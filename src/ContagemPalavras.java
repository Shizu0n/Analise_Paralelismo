import static org.jocl.CL.*;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.jocl.*;

/**
 * Conta quantas vezes uma palavra aparece em um texto de 3 formas:
 * serial na CPU, paralela na CPU (pool de threads) e paralela na GPU (OpenCL/JOCL).
 *
 * Regra de "palavra" (igual nos 3 métodos): sequência de letras a-z ou dígitos 0-9.
 * Todo o resto (espaço, pontuação, acentos) é separador. O texto é convertido para
 * minúsculas uma única vez ao ser lido, fora da medição de tempo.
 *
 * Uso:
 *   java -cp jocl-2.0.4/jocl-2.0.4.jar src/ContagemPalavras.java <arquivo.txt> <palavra>
 *   java -cp jocl-2.0.4/jocl-2.0.4.jar src/ContagemPalavras.java [palavra]   (benchmark completo -> CSV)
 */
public class ContagemPalavras {

    static final int AMOSTRAS = 10;

    // ---------------------------------------------------------------- SerialCPU
    static int serialCPU(String texto, String palavra) {
        int contagem = 0;
        for (String p : texto.split("[^a-z0-9]+")) {
            if (p.equals(palavra)) contagem++;
        }
        return contagem;
    }

    // -------------------------------------------------------------- ParallelCPU
    static int parallelCPU(String texto, String palavra, int numThreads) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(numThreads);
        List<Future<Integer>> partes = new ArrayList<>();
        int inicio = 0;
        for (int i = 1; i <= numThreads; i++) {
            int fim = Math.max(inicio, (int) ((long) texto.length() * i / numThreads));
            // avança o corte até um separador para não partir uma palavra ao meio
            while (fim < texto.length() && ehLetra(texto.charAt(fim))) fim++;
            String parte = texto.substring(inicio, fim);
            partes.add(pool.submit(() -> serialCPU(parte, palavra)));
            inicio = fim;
        }
        int total = 0;
        for (Future<Integer> f : partes) total += f.get();
        pool.shutdown();
        return total;
    }

    static boolean ehLetra(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
    }

    // -------------------------------------------------------------- ParallelGPU
    // Cada work-item da GPU olha uma posição i do texto e verifica se a palavra começa ali.
    static final String KERNEL =
        "bool ehLetra(uchar c) { return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'); }\n" +
        "__kernel void contar(__global const uchar *texto, const int n,\n" +
        "                     __global const uchar *palavra, const int m,\n" +
        "                     __global int *contagem) {\n" +
        "    int i = get_global_id(0);\n" +
        "    if (i + m > n) return;\n" +
        "    if (i > 0 && ehLetra(texto[i - 1])) return;   // precisa ser início de palavra\n" +
        "    if (i + m < n && ehLetra(texto[i + m])) return; // e terminar junto com ela\n" +
        "    for (int j = 0; j < m; j++) if (texto[i + j] != palavra[j]) return;\n" +
        "    atomic_inc(contagem);\n" +
        "}";

    static cl_context contexto;
    static cl_command_queue fila;
    static cl_kernel kernel;

    /** Cria contexto, fila e compila o kernel. Feito uma vez, fora da medição. */
    @SuppressWarnings("deprecation") // clCreateCommandQueue mantém compatibilidade com GPUs OpenCL 1.2
    static void iniciarGPU() {
        int[] qtd = new int[1];
        clGetPlatformIDs(0, null, qtd);
        cl_platform_id[] plataformas = new cl_platform_id[qtd[0]];
        clGetPlatformIDs(plataformas.length, plataformas, null);

        cl_platform_id plataforma = null;
        cl_device_id[] gpu = new cl_device_id[1];
        for (cl_platform_id p : plataformas) {
            if (clGetDeviceIDs(p, CL_DEVICE_TYPE_GPU, 1, gpu, null) == CL_SUCCESS) { plataforma = p; break; }
        }
        if (plataforma == null) throw new IllegalStateException("Nenhuma GPU com OpenCL encontrada.");
        setExceptionsEnabled(true);

        cl_context_properties props = new cl_context_properties();
        props.addProperty(CL_CONTEXT_PLATFORM, plataforma);
        contexto = clCreateContext(props, 1, gpu, null, null, null);
        fila = clCreateCommandQueue(contexto, gpu[0], 0, null);
        cl_program programa = clCreateProgramWithSource(contexto, 1, new String[] {KERNEL}, null, null);
        clBuildProgram(programa, 0, null, null, null, null);
        kernel = clCreateKernel(programa, "contar", null);
    }

    static int parallelGPU(String texto, String palavra) {
        // ISO-8859-1: 1 byte por caractere; o que não cabe vira '?' (separador, como nos outros métodos)
        byte[] bytesTexto = texto.getBytes(StandardCharsets.ISO_8859_1);
        byte[] bytesPalavra = palavra.getBytes(StandardCharsets.ISO_8859_1);
        int[] contagem = {0};

        cl_mem memTexto = clCreateBuffer(contexto, CL_MEM_READ_ONLY | CL_MEM_COPY_HOST_PTR,
            bytesTexto.length, Pointer.to(bytesTexto), null);
        cl_mem memPalavra = clCreateBuffer(contexto, CL_MEM_READ_ONLY | CL_MEM_COPY_HOST_PTR,
            bytesPalavra.length, Pointer.to(bytesPalavra), null);
        cl_mem memContagem = clCreateBuffer(contexto, CL_MEM_READ_WRITE | CL_MEM_COPY_HOST_PTR,
            Sizeof.cl_int, Pointer.to(contagem), null);

        clSetKernelArg(kernel, 0, Sizeof.cl_mem, Pointer.to(memTexto));
        clSetKernelArg(kernel, 1, Sizeof.cl_int, Pointer.to(new int[] {bytesTexto.length}));
        clSetKernelArg(kernel, 2, Sizeof.cl_mem, Pointer.to(memPalavra));
        clSetKernelArg(kernel, 3, Sizeof.cl_int, Pointer.to(new int[] {bytesPalavra.length}));
        clSetKernelArg(kernel, 4, Sizeof.cl_mem, Pointer.to(memContagem));

        clEnqueueNDRangeKernel(fila, kernel, 1, null, new long[] {bytesTexto.length}, null, 0, null, null);
        clEnqueueReadBuffer(fila, memContagem, CL_TRUE, 0, Sizeof.cl_int, Pointer.to(contagem), 0, null, null);

        clReleaseMemObject(memTexto);
        clReleaseMemObject(memPalavra);
        clReleaseMemObject(memContagem);
        return contagem[0];
    }

    // --------------------------------------------------------------------- main
    public static void main(String[] args) throws Exception {
        int nucleos = Runtime.getRuntime().availableProcessors();
        long t0 = System.nanoTime();
        iniciarGPU();
        System.out.printf(Locale.US, "Inicialização da GPU (fora da medição): %.0f ms%n", (System.nanoTime() - t0) / 1e6);

        if (args.length == 2) { // execução única, saída no formato pedido
            String texto = lerTexto(Path.of(args[0]));
            String palavra = validar(args[1]);
            medir("SerialCPU", () -> serialCPU(texto, palavra));
            medir("ParallelCPU", () -> parallelCPU(texto, palavra, nucleos));
            medir("ParallelGPU", () -> parallelGPU(texto, palavra));
            return;
        }

        String palavra = validar(args.length == 1 ? args[0] : "the");
        int[] threads = (nucleos > 8) ? new int[] {1, 2, 4, 8, nucleos} : new int[] {1, 2, 4, 8};
        List<Path> arquivos = new ArrayList<>();
        try (var lista = Files.newDirectoryStream(Path.of("Amostras"), "*.txt")) { lista.forEach(arquivos::add); }
        arquivos.sort(Comparator.comparingLong(p -> p.toFile().length()));

        Files.createDirectories(Path.of("resultados"));
        try (PrintWriter csv = new PrintWriter("resultados/resultados.csv", StandardCharsets.UTF_8)) {
            csv.println("arquivo,tamanho_bytes,metodo,threads,amostra,ocorrencias,tempo_ms");
            for (Path arq : arquivos) {
                String texto = lerTexto(arq);
                String nome = arq.getFileName().toString();
                String prefixo = nome + "," + Files.size(arq) + ",";
                System.out.println("\n=== " + nome + " (" + Files.size(arq) + " bytes), palavra \"" + palavra + "\" ===");

                // aquecimento (JIT da JVM) + checagem: os 3 métodos devem concordar
                int s = serialCPU(texto, palavra), c = parallelCPU(texto, palavra, nucleos), g = parallelGPU(texto, palavra);
                if (s != c || s != g) throw new IllegalStateException("Contagens divergentes: " + s + " / " + c + " / " + g);

                for (int a = 1; a <= AMOSTRAS; a++) {
                    csv.println(prefixo + "SerialCPU,1," + a + "," + medir("SerialCPU", () -> serialCPU(texto, palavra)));
                    for (int t : threads) {
                        csv.println(prefixo + "ParallelCPU," + t + "," + a + ","
                            + medir("ParallelCPU (" + t + " threads)", () -> parallelCPU(texto, palavra, t)));
                    }
                    csv.println(prefixo + "ParallelGPU,-," + a + "," + medir("ParallelGPU", () -> parallelGPU(texto, palavra)));
                }
            }
        }
        System.out.println("\nResultados salvos em resultados/resultados.csv");
    }

    static String lerTexto(Path arquivo) throws Exception {
        return Files.readString(arquivo).toLowerCase(Locale.ROOT);
    }

    static String validar(String palavra) {
        palavra = palavra.toLowerCase(Locale.ROOT);
        if (!palavra.matches("[a-z0-9]+")) throw new IllegalArgumentException("A palavra deve conter apenas letras a-z ou dígitos.");
        return palavra;
    }

    /** Executa o método, imprime "Nome: N ocorrências em X ms" e devolve "N,X" para o CSV. */
    static String medir(String nome, Callable<Integer> metodo) throws Exception {
        long inicio = System.nanoTime();
        int ocorrencias = metodo.call();
        double ms = (System.nanoTime() - inicio) / 1e6;
        System.out.printf(Locale.US, "%s: %d ocorrências em %.2f ms%n", nome, ocorrencias, ms);
        return String.format(Locale.US, "%d,%.3f", ocorrencias, ms);
    }
}
