# Rota Copiloto (Android)

App Android nativo em Kotlin + Jetpack Compose que funciona como copiloto somente-leitura para o **Uber Driver**:

- Lê ofertas de corrida na tela (`AccessibilityService`, sem clicar nem aceitar/recusar automaticamente).
- Calcula **lucro líquido**, **custo total**, **R$/km bruto**, **R$/km líquido**, **R$/hora líquido** e **nota do passageiro (`★`)** em tempo real.
- Exibe card flutuante compacto com pílulas coloridas independentes (`R$/KM`, `R$/HORA`, `NOTA`), faixa de líquido, avisos de região (**Evitar / Perto de casa**), atalhos de **mapa do embarque e desembarque** (inclusive no modo compacto) e aparência configurável (tempo de exibição, tamanho da fonte, opacidade e largura).
- Envia **notificação rápida** quando a oferta toca e quando a corrida é aceita, com botões diretos para abrir o **mapa do embarque** e do **desembarque**.
- Inclui **Pausar leitura**, **Modo voltar pra casa**, **metas diária/semanal/mensal (bruta ou líquida)**, **alertas de manutenção por hodômetro** e **mapa de horários mais lucrativos**.
- Aba **Gasolina** (abastecimentos): calcula o **consumo real (km/L)** pelo método tanque cheio a tanque cheio e usa sempre o **último preço do litro** do seu abastecimento mais recente.
- Sincroniza corridas (`public.auto_rides`), abastecimentos (`public.fuel_logs`) e metas/filtros bidirecionalmente com o **Supabase** do Rota web.
- Inclui **Simulador + teste de texto da Uber** e **Modo diagnóstico** local para facilitar ajustes caso a Uber mude o layout do card.

## 1. Preparar o Supabase

1. No painel do Supabase, abra **SQL Editor** e execute o arquivo [`../supabase-schema.sql`](../supabase-schema.sql) para criar a tabela `public.auto_rides` (mantendo `driver_data` intacta).
2. Em **Authentication → URL Configuration → Redirect URLs**, adicione:
   `rota://auth/callback`
3. Opcional: defina uma senha para sua conta em **Authentication → Users** para entrar sem depender da cota de 2 e-mails/hora do envio padrão do Supabase.

## 2. Baixar e atualizar o APK (GitHub Releases)

Sem precisar instalar o Android Studio e sem `.zip`:

1. Abra a aba **Releases** do repositório no GitHub e toque diretamente em **`rota-copiloto.apk`** para baixar.
2. As versões publicadas pela branch `main` usam **assinatura fixa** (via GitHub Secrets) — quando sair uma versão nova, o próprio app avisa em **Hoje** / **Ajustes → Atualizações**, baixa o `.apk` e instala **por cima**, mantendo dados, login e permissões.

> **Primeira troca de debug para release assinado:** como os APKs antigos usavam assinatura temporária de debug, essa única vez será preciso desinstalar a versão debug antiga antes de instalar o primeiro `rota-copiloto.apk` assinado. Daqui para frente todas as atualizações instalam por cima!

Para compilar localmente com Android Studio ou Gradle 8.10+ e JDK 17:

```bash
cd android
gradle testDebugUnitTest assembleDebug
```

## 3. Ativar permissões no celular Android

1. Abra o **Rota Copiloto** e vá em **Ajustes → 1. Permissões obrigatórias**.
2. **Android 13 ou superior (instalação por APK fora da Play Store):** toque em **Info do app**, depois no menu ⋮ (canto superior direito) e selecione **Permitir configurações restritas**.
3. Volte e ative:
   - **Acessibilidade** → `Rota Copiloto (leitura de corridas)`
   - **Sobreposição de tela** (card flutuante)
   - **Notificações**
4. Na aba **Hoje**, toque em **Testar card** para confirmar que o semáforo aparece por cima da tela.

## 4. Segurança e limitações

- **Estritamente somente leitura:** `canPerformGestures="false"`. O serviço nunca clica, não aceita e não recusa corridas automaticamente.
- **Mudanças de layout da Uber:** se alguma oferta não for lida corretamente, ative **Diagnóstico de layout da Uber** em Ajustes, receba uma oferta, copie o texto capturado e ajuste as regexes em `core/UberOfferParser.kt`.
- **Reconciliação de valores:** gorjetas, pedágios ou alterações durante a corrida podem diferir da oferta inicial; use o botão **Ajustar** na notificação, no app Android ou no Rota web (**Turnos → Corridas capturadas**).
