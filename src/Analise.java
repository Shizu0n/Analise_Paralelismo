import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Lê resultados/resultados.csv, imprime uma tabela (média, desvio padrão e speedup)
 * em Markdown e gera dois gráficos de barras em PNG usando apenas Java (AWT).
 *
 * Uso: java src/Analise.java
 */
public class Analise {

    public static void main(String[] args) throws Exception {
        // chave "arquivo|serie" -> tempos das amostras
        Map<String, List<Double>> tempos = new LinkedHashMap<>();
        List<String> arquivos = new ArrayList<>();
        List<String> seriesThreads = new ArrayList<>();
        Map<String, String> tamanhos = new HashMap<>();

        List<String> linhas = Files.readAllLines(Path.of("resultados/resultados.csv"));
        for (String linha : linhas.subList(1, linhas.size())) {
            String[] c = linha.split(","); // arquivo,tamanho,metodo,threads,amostra,ocorrencias,tempo_ms
            String arquivo = c[0].replaceAll("-\\d+\\.txt", "");
            String serie = c[2].equals("ParallelCPU") ? "ParallelCPU " + c[3] + "t" : c[2];
            tempos.computeIfAbsent(arquivo + "|" + serie, k -> new ArrayList<>()).add(Double.parseDouble(c[6]));
            if (!arquivos.contains(arquivo)) arquivos.add(arquivo);
            if (c[2].equals("ParallelCPU") && !seriesThreads.contains(serie)) seriesThreads.add(serie);
            tamanhos.put(arquivo, String.format("%.2f MB", Long.parseLong(c[1]) / 1e6));
        }

        Map<String, Double> media = new HashMap<>();
        System.out.println("| Arquivo | Método | Média (ms) | Desvio padrão (ms) | Speedup vs Serial |");
        System.out.println("|---|---|---:|---:|---:|");
        for (var e : tempos.entrySet()) {
            double m = e.getValue().stream().mapToDouble(d -> d).average().orElse(0);
            double dp = Math.sqrt(e.getValue().stream().mapToDouble(d -> (d - m) * (d - m)).sum() / (e.getValue().size() - 1));
            media.put(e.getKey(), m);
            String[] k = e.getKey().split("\\|");
            double serial = media.get(k[0] + "|SerialCPU"); // SerialCPU vem primeiro no CSV
            System.out.printf(Locale.US, "| %s (%s) | %s | %.2f | %.2f | %.2fx |%n", k[0], tamanhos.get(k[0]), k[1], m, dp, serial / m);
        }

        String maxThreads = seriesThreads.get(seriesThreads.size() - 1);
        grafico("Tempo médio por método (palavra \"the\")", arquivos,
            List.of("SerialCPU", maxThreads, "ParallelGPU"), media, "resultados/grafico_metodos.png");
        List<String> comThreads = new ArrayList<>(List.of("SerialCPU"));
        comThreads.addAll(seriesThreads);
        grafico("ParallelCPU variando o número de threads", arquivos, comThreads, media, "resultados/grafico_threads.png");
        System.out.println("\nGráficos salvos em resultados/");
    }

    /** Gráfico de barras agrupadas: um grupo por arquivo, uma barra por série. */
    static void grafico(String titulo, List<String> grupos, List<String> series, Map<String, Double> media, String saida)
            throws Exception {
        int largura = 900, altura = 500, margem = 70;
        Color[] cores = {new Color(0x4E79A7), new Color(0xF28E2B), new Color(0x59A14F),
                         new Color(0xE15759), new Color(0x76B7B2), new Color(0xB07AA1)};
        BufferedImage img = new BufferedImage(largura, altura, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, largura, altura);

        double max = 0;
        for (String gr : grupos) for (String s : series) max = Math.max(max, media.get(gr + "|" + s));

        int larguraGrupo = (largura - 2 * margem) / grupos.size();
        int larguraBarra = (larguraGrupo - 40) / series.size();
        int base = altura - margem, alturaUtil = altura - 2 * margem - 20;
        g.setFont(new Font("SansSerif", Font.PLAIN, 11));
        for (int gi = 0; gi < grupos.size(); gi++) {
            int x0 = margem + gi * larguraGrupo + 20;
            for (int si = 0; si < series.size(); si++) {
                double v = media.get(grupos.get(gi) + "|" + series.get(si));
                int h = (int) (v / max * alturaUtil), x = x0 + si * larguraBarra;
                g.setColor(cores[si % cores.length]);
                g.fillRect(x, base - h, larguraBarra - 4, h);
                g.setColor(Color.DARK_GRAY);
                g.drawString(String.format(Locale.US, "%.1f", v), x, base - h - 4);
            }
            g.setColor(Color.BLACK);
            g.drawString(grupos.get(gi), x0 + (larguraGrupo - 40) / 2 - 30, base + 20);
        }
        g.drawLine(margem, base, largura - margem, base);
        g.drawString("tempo médio (ms) - menor é melhor", margem, altura - 15);

        // título e legenda
        g.setFont(new Font("SansSerif", Font.BOLD, 16));
        g.drawString(titulo, margem, 30);
        g.setFont(new Font("SansSerif", Font.PLAIN, 12));
        for (int si = 0; si < series.size(); si++) {
            int x = margem + si * 130;
            g.setColor(cores[si % cores.length]);
            g.fillRect(x, 42, 12, 12);
            g.setColor(Color.BLACK);
            g.drawString(series.get(si), x + 16, 53);
        }
        ImageIO.write(img, "png", new File(saida));
    }
}
