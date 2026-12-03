# Módulo `design`

Componentes Compose que as áreas do `app` reaproveitam. Depende do `core` para os tipos (`ApiError`, `Money`, `BusinessDate`) e nunca para chamar o servidor: o detekt barra aqui os mesmos imports que barra no `app` ([ADR 0008](../adr/0008-fronteira-core-sdk.md)).

## Peças

- `theme/`, `layout/AppScaffold.kt`: tema e moldura da janela.
- `table/`: `TableState` (`table/TableState.kt:30`) lista por cursor, uma página por vez. Ordenação e filtro valem só sobre o que já foi carregado. `refresh` troca tudo de uma vez quando a primeira página nova chega.
- `form/`, `input/`: campos com erro local só depois de `touched` e erro do servidor na hora (por `field` do problema). Entradas de dinheiro (`1.234,56`, escala 2), data, telefone e CPF/CNPJ, com os dígitos verificadores conferidos.
- `feedback/`: estados de carga, erro e vazio. O texto de erro é sempre o `userMessage`, nunca a causa nem o `code` (`feedback/States.kt:17`).
- `approval/ApprovalDialog.kt`: login, PIN mascarado e motivo de quem aprova uma ação que o servidor pediu com `403 APPROVAL_REQUIRED`.
- `pdf/`: o visualizador e as ações "Salvar como…" e "Imprimir" dos documentos do servidor. `export/FileExport.kt`: "Salvar como…" de exportações (CSV, XLSX).

## Regras e porquês

- **PDF só em memória** ([ADR 0009](../adr/0009-documentos-pdf-e-impressao.md)). O PDFBox, por padrão, varre as fontes do sistema e grava `.pdfbox.cache` em `user.home`. `PdfBoxSetup.install()` (`pdf/PdfBoxSetup.kt:22`) troca o mapper de fontes por um embutido e cala os loggers, e precisa rodar antes de qualquer classe de fonte do PDFBox (o `PdfDocumentState` já o chama). A tarefa `noDiskTest`, no `check`, roda os testes do pacote `pdf.nodisk` numa JVM com `java.io.tmpdir` e `user.home` novos e falha se algo for gravado.
- **O disco só recebe o que o usuário pediu.** "Salvar como…" grava os bytes como vieram, no destino escolhido, sem arquivo temporário. O nome sugerido é composto por quem chama (prefixo fixo e datas ISO), nunca com texto vindo do servidor ou do usuário.
- **A API pública não expõe o PDFBox.** Ele é `implementation` do `design`; o `app` o tem só nos testes.
- **Windows.** O `FileDialog` do Windows ignora o `FilenameFilter`. Por isso o filtro vai também no nome pré-preenchido, e quem chama confere a extensão de novo (`pdf/OpenFileChooser.kt:13`).
- **Dado sensível fora do `toString`**: PIN, documento e bytes de arquivo.

## Testes

Os testes ficam em `design/src/test/`, com o `compose.uiTest` e os nativos de Linux e Windows no classpath de teste. Como no `core`, a tarefa `test` isola `java.util.prefs` e `java.io.tmpdir`.
