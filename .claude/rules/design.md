---
paths:
  - "design/src/**"
---
- O `design` não chama o servidor: só tipos do `core` e modelos do `sdk` (ADR 0008).
- PDF só em memória (ADR 0009): `PdfBoxSetup.install()` antes de qualquer classe de fonte do PDFBox; nenhum arquivo temporário; o disco só recebe o "Salvar como…" no destino do usuário.
- Teste que prova "não grava em disco" vai no pacote `pdf.nodisk`, que só roda na tarefa `noDiskTest`.
- A API pública não expõe tipos do PDFBox.
- Erro na tela é sempre o `userMessage`, nunca a causa nem o `code`.
Detalhes: docs/modules/design.md.
