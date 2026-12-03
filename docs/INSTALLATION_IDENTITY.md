# Identidade persistente e tentativas de atribuição

Parte do candidato Android 3.0.0, ainda não publicado. A API medida depende do
protocolo candidato do backend/portal; este SDK não habilita produção ou cobrança.

O SDK grava um UUID v4 minúsculo por tenant e instalação em SQLite dentro de
`Context.getNoBackupFilesDir()`. Transação exclusiva e `synchronous=FULL` fazem o
commit antes da rede. Nova instância do cliente ou rotação da chave móvel
preserva o UUID; outro tenant recebe outro UUID. O segredo do produtor de consumo
nunca é recebido nem armazenado pelo SDK.

Usar `BridgeeSDK.create(...)` para uma instância independente ao reconfigurar
tenant/provider. O singleton legado continua disponível; a ponte RN nova não o
usa. MatchResponse.getMatchState distingue resolved, unmatched, dry_run e
native_google_preserved, sem confirmar pagamento. HTTP 404 retorna unmatched
sem claim de entrega; uma captura tardia pode ser resolvida em outra tentativa.

Um lock de arquivo serializa a criação entre processos, além da exclusão na
transação SQLite. Arquivo existente truncado também falha fechado; não é tratado
como instalação nova. O teste de concorrência usa instâncias em threads no JVM;
concorrência entre processos Android ainda exige teste em aparelho. Lock ocupado
falha sem esperar por um processo suspenso; não cria outro ID.

Segundo a [documentação Android de Auto Backup](https://developer.android.com/identity/data/autobackup),
o diretório no-backup é excluído do backup automático. O SDK não pede permissões
adicionais nem muda a política de backup do app. Ainda é necessário verificar
restore/migração do app e reinstalação em aparelhos reais. Limpar dados ou remover
o app cria uma instalação nova; o SDK não mantém um identificador entre apps.

Corrupção ou falha de gravação retorna `installation_store_unavailable`, sem
gerar outro ID ou enviar a consulta. Há um handler próprio que impede a exclusão
automática de um banco corrompido pelo handler padrão Android. Não apagar esse
arquivo como tentativa automática de recuperar um erro.

`firstOpenWithConsent(bundle,true,false,callback)` envia
`consent_granted:true` e `installation_id` como campos próprios, fora de metadata.
Metadata do app não pode substituir esse ID. Consentimento negado e preservação
de Google continuam sem acessar a API. A chamada antiga `firstOpen` permanece
disponível para compatibilidade, mas não inventa consentimento e não atende ao
contrato do caminho medido que exige consentimento explícito.

Match pode ser repetido com o mesmo UUID depois de erro de rede ou numa próxima
abertura. Este incremento não implementa um agendador automático de retries. O
backend candidato não congela resultados sem captura: uma abertura anterior ao
processamento da fila pode encontrar a campanha na tentativa seguinte.

A entrega de campanha possui uma reivindicação SQLite separada. Assim, repetir
match não exige repetir eventos em Firebase. A reivindicação é comprometida antes
de chamar o AnalyticsProvider. Isso é uma tentativa no máximo uma vez, não uma
garantia de exatamente uma entrega: crash ou falha do provider depois do commit
pode perder a entrega ou deixar propriedades/eventos parciais. Firebase continua
dono de `first_open` e `purchase`.

`dryRun=true` agora encerra firstOpen com UTMs vazias, sem rede, identidade ou
analytics. Antes, dryRun só suprimia analytics e ainda consultava o tenant real.
Para testar a atribuição, usar um tenant de teste separado, com dryRun falso,
consentimento concedido e sem saldo live. Essa mudança precisa entrar na migração.

O transporte usa três segundos para conectar, doze segundos de read timeout e
desconexão por deadline de vinte segundos, coordenados com a autorização do
backend. Redirects continuam desativados. Os limites não incluem eventual espera
na fila local do executor ou resolução do Install Referrer antes do transporte.

O host deve preservar elegibilidade e distinguir atualização/usuários existentes;
não faturar upgrade do SDK ou reengajamento como instalação nova.
O UUID declarado não atesta um aparelho ou instalação legítima. Chave móvel é
extraível; fraude/replay e identidade do app precisam de validação no serviço.
O wrapper anterior que bloqueia firstOpen após uma única reivindicação de host
também precisa ser atualizado para permitir tentativas recuperáveis de match.

Testes usam Robolectric e SQLite nativo para reabertura de banco, concorrência,
escopo, claim independente e preservação do arquivo corrompido. Isso não substitui
kill/restart de processo Android, instalação pela Play Store, DDL, UL ou GA4 reais.
