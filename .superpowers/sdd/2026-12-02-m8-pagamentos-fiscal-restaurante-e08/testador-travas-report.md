# Relatório do testador: travas e fixtures do roteiro-m8

Commit: 8bb7e458 test(m8): fixtures e travas do pacote passam a incluir o roteiro-m8.md

## Alterações
- tests/lib/fixtures.sh: make_fake_jars cria o roteiro-m8.md falso.
- test_fechamento_automatico_ataque.sh: lista de roteiros inclui o m8 (aviso próprio do m8, igual ao do roteiro real, exato); pacote confere o m8 byte a byte.
- test_package_roteiro_m3_ataque.sh: README confere "(leva atual" uma vez, apontando o roteiro mais novo; nenhum "(gate atual)" restante; roteiro-m5 segue ligado como "a demo acumulada do M1 ao M5".
- Novo tests/test_package_roteiro_m8_ataque.sh: sem m8 sai 1 sem pacote pela metade e culpa só o m8; pacote anterior intacto; m5 e m8 vão byte a byte e distintos; só m5 ausente culpa o m5; m8 diretório sai 1. Mutante (cp do m8 removido do package.sh, revertido) deixou o teste vermelho.

## Suíte: `timeout 1200 bash tests/run.sh`
Resumo: 94 arquivos, 4 falhas, 1 com casos pulados. Vermelhos: test_package_roteiro_m2/m3/m4/m5_ataque.sh. Os outros 5 dos 9 originais ficaram verdes.

## Defeito de produto (testes vermelhos mantidos)
Os passos 0 e 1 dos roteiros-m1 a m5 listam o conteúdo do pacote ("Ela tem as pastas..." e "a lista tem `app`...") sem `roteiro-m8.md`, mas o package.sh agora o gera. Falha: "passo 0/1 do roteiro-mN lista exatamente o que o package.sh gera" (esperado inclui roteiro-m8.md). Precedente: a M5 E05 acrescentou o m5 às listas dos roteiros antigos. Correção (do desenvolvedor): citar `roteiro-m8.md` nessas duas frases de cada roteiro m1 a m5.
