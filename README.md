# Análise comparativa de algoritmos com uso de paralelismo

Paulo Shizuo Vasconcelos Tatibana, matrícula 2410463

Repositório: https://github.com/Shizu0n/Analise_Paralelismo

## Resumo

Comparei três versões em Java de um mesmo programa, que conta quantas vezes uma palavra aparece em um texto: SerialCPU (laço simples), ParallelCPU (pool de threads) e ParallelGPU (OpenCL com a biblioteca JOCL). Os testes usaram três livros do Project Gutenberg, com tamanhos entre 0,89 MB e 2,23 MB e em dois idiomas. Cada configuração foi executada 10 vezes, e na versão paralela em CPU variei o número de threads entre 1, 2, 4, 8 e 12. Os tempos foram salvos em CSV e resumidos por média, desvio padrão e speedup, com gráficos gerados pelo próprio Java. A GPU venceu em todos os textos, de 4,9x a 17,1x mais rápida que a versão serial, e o tempo dela quase não mudou com o tamanho do texto. A CPU paralela chegou a cerca de 3,7x com 12 threads, mas ganhou pouco depois de 8.

## Introdução

Contar palavras é um problema que se divide bem: cada pedaço do texto pode ser contado sem depender dos outros, e no final basta somar as contagens. Por isso ele serve para medir quanto cada forma de paralelismo custa e quanto ela devolve.

Os três métodos estão em [`src/ContagemPalavras.java`](src/ContagemPalavras.java):

| Método | Como funciona |
|---|---|
| `serialCPU` | Quebra o texto em palavras com `split` e percorre a lista em um laço, comparando cada uma com a palavra procurada. |
| `parallelCPU` | Corta o texto em N partes, ajustando os cortes para não partir palavras ao meio. Cada parte vai para uma thread de um `ExecutorService` de tamanho fixo, que roda a mesma lógica da versão serial, e as contagens são somadas no final. |
| `parallelGPU` | Envia o texto para a GPU com 1 byte por caractere. Cada *work-item* do kernel OpenCL olha uma posição do texto e, se a palavra inteira começa ali, soma 1 a um contador com `atomic_inc`. |

Os três métodos usam a mesma definição de palavra: uma sequência de letras `a-z` ou dígitos `0-9`, sem diferença entre maiúsculas e minúsculas. Espaços, pontuação e letras acentuadas contam como separadores. Assim as três versões chegam sempre ao mesmo número, e o programa confere isso antes de começar a medir.

Exemplo de uma execução única (`Amostras/MobyDick-217452.txt`, palavra `whale`):

```
Inicialização da GPU (fora da medição): 128 ms
SerialCPU: 1244 ocorrências em 79.26 ms
ParallelCPU: 1244 ocorrências em 97.00 ms
ParallelGPU: 1244 ocorrências em 8.89 ms
```

Aqui a versão paralela em CPU saiu mais lenta que a serial porque, numa execução isolada, o compilador JIT da JVM ainda não otimizou o código. No benchmark isso é resolvido com uma rodada de aquecimento antes das medições.

## Metodologia

Ambiente de teste:

| Item | Valor |
|---|---|
| CPU | Intel Core i5-1235U (10 núcleos: 2 de desempenho + 8 de eficiência, 12 threads) |
| GPU | Intel Iris Xe Graphics (integrada, divide a memória RAM com a CPU) |
| Memória | 16 GB |
| Sistema | Windows 11 |
| Java | OpenJDK 21 (Temurin) |
| OpenCL | JOCL 2.0.4 |

Dados de entrada (pasta `Amostras/`), com a palavra `the`:

| Arquivo | Tamanho | Idioma | Ocorrências de "the" |
|---|---:|---|---:|
| Dracula | 0,89 MB | Inglês | 8104 |
| Moby Dick | 1,28 MB | Inglês | 14727 |
| Don Quijote | 2,23 MB | Espanhol | 188 |

Como Don Quijote está em espanhol, "the" quase só aparece no texto da licença do Gutenberg. Isso permite ver se o número de ocorrências pesa no tempo. Não pesou de forma perceptível: o tempo acompanhou o tamanho do arquivo.

O benchmark (o `main` executado sem o nome de um arquivo) segue estes passos:

1. Inicializa a GPU uma única vez: plataforma, contexto, fila e compilação do kernel. Isso leva cerca de 125 ms (perto de 1 s na primeira vez que roda na máquina, antes de o driver guardar o kernel compilado em cache) e fica fora da medição, já que numa aplicação real esse custo só é pago uma vez.
2. Lê cada arquivo e converte o texto para minúsculas, também fora da medição.
3. Executa os três métodos uma vez para aquecer a JVM e confere se as contagens batem.
4. Mede 10 amostras de cada configuração: SerialCPU, ParallelCPU com 1, 2, 4, 8 e 12 threads, e ParallelGPU.
5. Mede o tempo com `System.nanoTime()` antes e depois da chamada do método. Na GPU o tempo inclui converter o texto para bytes, copiar para a GPU, executar o kernel e ler o resultado. Na ParallelCPU inclui a criação do pool de threads.
6. Grava cada medição como uma linha de [`resultados/resultados.csv`](resultados/resultados.csv), com as colunas `arquivo,tamanho_bytes,metodo,threads,amostra,ocorrencias,tempo_ms`.

A análise estatística fica em [`src/Analise.java`](src/Analise.java). Para cada arquivo e método ele calcula a média, o desvio padrão amostral e o *speedup* (`tempo médio serial / tempo médio do método`), e desenha os gráficos em PNG usando só Java (AWT), sem outras bibliotecas.

## Resultados e Discussão

| Arquivo | Método | Média (ms) | Desvio padrão (ms) | Speedup vs Serial |
|---|---|---:|---:|---:|
| Dracula (0,89 MB) | SerialCPU | 20.25 | 5.18 | 1.00x |
| Dracula (0,89 MB) | ParallelCPU 1t | 20.20 | 2.90 | 1.00x |
| Dracula (0,89 MB) | ParallelCPU 2t | 11.75 | 3.10 | 1.72x |
| Dracula (0,89 MB) | ParallelCPU 4t | 7.45 | 0.66 | 2.72x |
| Dracula (0,89 MB) | ParallelCPU 8t | 6.00 | 3.10 | 3.37x |
| Dracula (0,89 MB) | ParallelCPU 12t | 9.32 | 10.51 | 2.17x |
| Dracula (0,89 MB) | ParallelGPU | 4.17 | 1.56 | 4.86x |
| MobyDick (1,28 MB) | SerialCPU | 25.23 | 1.42 | 1.00x |
| MobyDick (1,28 MB) | ParallelCPU 1t | 25.09 | 0.72 | 1.01x |
| MobyDick (1,28 MB) | ParallelCPU 2t | 14.34 | 1.16 | 1.76x |
| MobyDick (1,28 MB) | ParallelCPU 4t | 9.62 | 0.61 | 2.62x |
| MobyDick (1,28 MB) | ParallelCPU 8t | 6.97 | 1.62 | 3.62x |
| MobyDick (1,28 MB) | ParallelCPU 12t | 6.82 | 1.49 | 3.70x |
| MobyDick (1,28 MB) | ParallelGPU | 2.45 | 0.49 | 10.29x |
| DonQuixote (2,23 MB) | SerialCPU | 48.35 | 9.65 | 1.00x |
| DonQuixote (2,23 MB) | ParallelCPU 1t | 53.60 | 15.39 | 0.90x |
| DonQuixote (2,23 MB) | ParallelCPU 2t | 29.79 | 14.55 | 1.62x |
| DonQuixote (2,23 MB) | ParallelCPU 4t | 22.31 | 9.63 | 2.17x |
| DonQuixote (2,23 MB) | ParallelCPU 8t | 16.82 | 18.13 | 2.87x |
| DonQuixote (2,23 MB) | ParallelCPU 12t | 12.97 | 10.50 | 3.73x |
| DonQuixote (2,23 MB) | ParallelGPU | 2.83 | 0.57 | 17.11x |

![Tempo médio por método](resultados/grafico_metodos.png)

![ParallelCPU variando o número de threads](resultados/grafico_threads.png)

A GPU foi a mais rápida nos três textos, sempre entre 2,5 e 4,2 ms. Com arquivos desse tamanho, quase todo esse tempo é gasto em criar os buffers, disparar o kernel e ler o resultado de volta; a contagem em si é rápida. Como esse custo é fixo, o speedup aumenta com o texto: 4,9x no Dracula (0,89 MB), 10,3x no Moby Dick (1,28 MB) e 17,1x no Don Quijote (2,23 MB).

O tempo da versão serial cresceu mais ou menos na proporção do tamanho do arquivo (20, 25 e 48 ms), enquanto o da GPU ficou praticamente parado. Isso sugere que, nesses volumes, a GPU ainda está longe do limite.

Na CPU, a versão paralela com 1 thread empatou com a serial ou perdeu dela, porque paga a criação do pool sem dividir nada. O ganho sobe até 4 a 8 threads (cerca de 2,6x a 3,6x) e depois quase para. Faz sentido para este processador: só 2 dos 10 núcleos são de desempenho, os outros 8 são núcleos de eficiência, mais lentos, e todas as threads dividem a mesma memória e o mesmo coletor de lixo, que trabalha bastante porque o `split` cria milhares de strings. A Lei de Amdahl prevê esse comportamento, já que a parte que não roda em paralelo (dividir o texto, criar as threads, somar os resultados) limita o ganho total.

No Dracula, o menor arquivo, 12 threads foi pior que 8. Com menos de 1 MB cada thread recebe pouco trabalho, e o custo de criar e coordenar as threads passa a pesar mais que a divisão do trabalho.

O número de ocorrências quase não influenciou o tempo. Don Quijote tem 188 ocorrências de "the" e o Dracula tem 8104, mas o tempo seguiu o tamanho dos arquivos.

Alguns desvios padrão ficaram altos, chegando a 18 ms. Os testes rodaram em um notebook, onde a frequência da CPU varia com o turbo e a economia de energia, o coletor de lixo para a execução de tempos em tempos e outros processos disputam a máquina. Tirar a média de 10 amostras diminui esse ruído, mas não o elimina.

Limitações do experimento:

- A versão GPU compara bytes diretamente, sem `split` e sem criar objetos. Parte da vantagem dela vem dessa diferença de algoritmo, além do paralelismo.
- A GPU usada é integrada e divide a RAM com a CPU, então copiar os dados para ela é barato. Em uma GPU dedicada, a transferência pelo barramento PCIe pesaria mais.
- A inicialização da GPU (cerca de 125 ms) ficou fora da medição. Se fosse incluída, a GPU perderia para a CPU em uma contagem única de um texto pequeno.

## Conclusão

Com o OpenCL já inicializado, a GPU foi a melhor opção em todos os volumes testados, e a vantagem cresceu junto com o texto porque o tempo dela é quase todo custo fixo. A CPU com pool de threads é simples de implementar e chegou a cerca de 3,7x, mas neste processador híbrido o ganho diminui depois de 4 a 8 threads, e em textos pequenos threads demais atrapalham. A versão serial só compete em execuções isoladas e textos pequenos, quando o custo de preparar o paralelismo (criar o pool ou inicializar a GPU) não chega a se pagar. Entre os fatores observados, o que mais influenciou o tempo foi o tamanho da entrada; o número de ocorrências da palavra quase não pesou.

## Como executar

Requisitos:

- Java 11 ou superior (testado com Java 21).
- Driver de vídeo com suporte a OpenCL (Intel, NVIDIA ou AMD). No Windows, o arquivo `C:\Windows\System32\OpenCL.dll` vem junto com o driver da placa de vídeo.

### Biblioteca JOCL (já incluída no repositório)

O projeto usa uma única biblioteca externa, o `jocl-2.0.4.jar`, que precisa estar em `jocl-2.0.4/jocl-2.0.4.jar`, na raiz do projeto, como já está no repositório. O JAR traz a DLL nativa para Windows, Linux e macOS e a extrai sozinho na primeira execução, então não é preciso copiar DLL nenhuma. Basta colocar o JAR no *classpath*:

- Linha de comando: opção `-cp jocl-2.0.4/jocl-2.0.4.jar` (comandos abaixo).
- VS Code: já está configurado em `.vscode/settings.json` (`java.project.referencedLibraries`); é só abrir a pasta do projeto.
- Eclipse: botão direito no projeto → *Build Path* → *Add External Archives* → selecionar o JAR.
- IntelliJ: *File* → *Project Structure* → *Libraries* → *+* → selecionar o JAR.
- NetBeans: *Properties* → *Libraries* → *Add JAR/Folder*.

### Comandos (na raiz do projeto)

Contar uma palavra em um arquivo:

```
java -cp jocl-2.0.4/jocl-2.0.4.jar src/ContagemPalavras.java Amostras/Dracula-165307.txt dracula
```

Rodar o benchmark completo sobre todos os `.txt` de `Amostras/`, gerando `resultados/resultados.csv` (a palavra é opcional; sem ela, o programa usa `the`):

```
java -cp jocl-2.0.4/jocl-2.0.4.jar src/ContagemPalavras.java the
```

Calcular as estatísticas e gerar os gráficos PNG em `resultados/` a partir do CSV:

```
java src/Analise.java
```

Nenhum desses comandos precisa de `javac`, porque a partir do Java 11 o `java` compila e executa o arquivo direto.

### Estrutura

```
Analise_Paralelismo/
├── Amostras/                 textos de entrada
├── jocl-2.0.4/jocl-2.0.4.jar biblioteca OpenCL para Java
├── src/ContagemPalavras.java SerialCPU, ParallelCPU, ParallelGPU e benchmark
├── src/Analise.java          estatísticas e gráficos
├── resultados/               CSV e gráficos gerados
└── relatorio/relatorio.tex   código LaTeX do relatório (gera o README.pdf)
```

## Referências

1. JOCL: Java bindings for OpenCL. Disponível em: http://www.jocl.org
2. Khronos Group. *The OpenCL Specification*. Disponível em: https://www.khronos.org/opencl/
3. Oracle. *Java SE 21 API: java.util.concurrent.ExecutorService*. Disponível em: https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/util/concurrent/ExecutorService.html
4. AMDAHL, G. M. Validity of the single processor approach to achieving large scale computing capabilities. *AFIPS Spring Joint Computer Conference*, 1967.
5. Project Gutenberg (fonte dos textos). Disponível em: https://www.gutenberg.org

## Anexos

O código completo está no GitHub: https://github.com/Shizu0n/Analise_Paralelismo

- [`src/ContagemPalavras.java`](src/ContagemPalavras.java): métodos SerialCPU, ParallelCPU e ParallelGPU e o benchmark.
- [`src/Analise.java`](src/Analise.java): estatísticas e geração dos gráficos.
