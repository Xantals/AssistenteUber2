# Assistente de Corridas (Android Nativo)

Aplicativo Android nativo em **Kotlin + Jetpack Compose** para auxiliar motoristas do **Uber Driver**, identificando automaticamente apenas os **cartões brancos de solicitação de novas corridas** e anunciando suas informações por voz em Português Brasileiro (inclusive via fone ou Bluetooth do veículo).

## O que este projeto faz (e o que NÃO faz)

- Identifica cartões reais de solicitação de corrida via **MediaProjection + Google ML Kit OCR local (100% offline)** e leitura opcional somente leitura de interface (`AccessibilityService` restrito a `com.ubercab.driver` com `canPerformGestures="false"`).
- **Não** lê tela inicial, mapa de preço dinâmico, oportunidades, missões ou notificações comuns.
- **Não** aceita, rejeita, clica ou interage com nenhum botão do Uber Driver.
- **Não** envia capturas de tela nem dados de passageiros para servidores externos.

## Como gerar o APK instalável pelo GitHub (passo a passo)

1. Crie um novo repositório no **GitHub** (público ou privado).
2. Envie todos os arquivos deste projeto para o repositório (mantenha a pasta `.github/workflows/build-apk.yml`).
3. No GitHub, abra a aba **Actions**.
4. O workflow **Gerar APK Android** será executado automaticamente a cada `push` (ou clique em **Run workflow**).
5. Ao concluir com sucesso, role até a seção **Artifacts** na execução do workflow e baixe **`AssistenteDeCorridas-debug-apk`** (ou `AssistenteDeCorridas-release-apk`).
6. Extraia o arquivo `.zip` baixado no celular e toque no `.apk`.
7. Se o Android pedir autorização, ative **Permitir desta fonte** (*Instalar apps desconhecidos*).

## Configuração no celular após instalar

1. Abra o **Assistente de Corridas**.
2. Toque em **CONFIGURAÇÕES** para escolher os 12 campos, prioridades, ordem de leitura, velocidade e voz em Português (Brasil).
3. Toque em **INICIAR MONITORAMENTO** e aceite as permissões de notificação, Bluetooth e captura de tela (`MediaProjection`).
4. Opcionalmente, libere a otimização de bateria e ative o serviço de leitura em **Acessibilidade**.
5. Abra o **Uber Driver** e fique online.

## Limitações técnicas conhecidas do Android

- **Consentimento de captura (Android 10–15):** o sistema Android exige que o usuário aprove o diálogo de captura de tela ao iniciar o monitoramento. Se a permissão for revogada, o app detecta e muda imediatamente para *Permissão necessária*.
- **Proteção `FLAG_SECURE`:** se uma versão futura do Uber Driver marcar a janela com `FLAG_SECURE`, o Android retornará quadros pretos na captura. O app detecta quadros escuros consecutivos e alerta o motorista sem inventar leituras.
- **Acessibilidade e Google Play:** o uso de `AccessibilityService` possui restrições na Play Store caso o app não seja distribuído como ferramenta de acessibilidade. Por isso, o mecanismo principal é `MediaProjection + ML Kit OCR` local, mantendo a acessibilidade como complemento opcional e estritamente somente leitura.
- **Bluetooth veicular:** em alguns sistemas multimídia automotivos, o áudio só sai nas caixas do carro quando a fonte de mídia do veículo está selecionada em *Bluetooth Audio*.
