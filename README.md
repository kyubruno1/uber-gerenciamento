# Escopo do projeto — Controle de lucro para motorista de app

## Implementação do MVP

O protótipo funcional está implementado como site estático. Abra `index.html` no navegador ou publique os arquivos deste repositório no GitHub Pages. Não há instalação de dependências nem servidor de aplicação.

### Publicar no GitHub Pages

1. Envie os arquivos do projeto para um repositório GitHub.
2. No repositório, abra **Settings → Pages**.
3. Em **Build and deployment**, escolha **Deploy from a branch**, selecione a branch principal e a pasta **/(root)**, e salve.
4. Aguarde o endereço do site aparecer na mesma tela de Pages.

O GitHub Pages é uma boa opção para manter este MVP acessível porque ele é um site estático. Os registros ficam no `localStorage` do navegador usado. Eles não são enviados ao GitHub, não sincronizam entre dispositivos e podem ser perdidos se os dados do navegador forem apagados. Antes de trocar de aparelho ou limpar os dados do navegador, exporte o CSV em **Relatórios**. Para sincronização e backup automático, será necessário adicionar um backend ou armazenamento em nuvem com autenticação.

### O que está implementado

- Visão geral com ganhos, custos, lucro estimado, caixa e métricas por hora/km.
- Cadastro, edição, duplicação e exclusão de turnos.
- Cadastro e exclusão de despesas, com indicação se entram no lucro ou apenas no caixa.
- Configuração de combustível por despesa real ou estimativa por km, provisões de manutenção e pneus e custos fixos mensais.
- Relatório por intervalo e exportação CSV.
- Importação de extratos Uber em CSV com mapeamento de colunas, prévia, deduplicação por ID da viagem e remoção por lote.

Despesas e turnos permanecem editáveis manualmente. A importação CSV lê o arquivo no navegador, não o envia a outro serviço e salva as viagens na conta Supabase do motorista.

## Conectar o Supabase

1. Crie um projeto no Supabase e escolha uma região próxima (São Paulo, se disponível).
2. No painel, abra **SQL Editor → New query**, cole o conteúdo de `supabase-schema.sql` e execute. A tabela guarda um documento por usuário; RLS limita leitura e escrita ao usuário autenticado.
3. Em **Authentication → URL Configuration**, defina como **Site URL** o endereço local de desenvolvimento ou o endereço final do GitHub Pages. Adicione os mesmos endereços em **Redirect URLs**. Para Pages de projeto, use a URL completa, incluindo `/nome-do-repositorio/`.
4. Em **Authentication → Sign In / Providers**, confirme que **Email** está habilitado. O app usa link de acesso por e-mail. Em **Authentication → Settings** (a seção de configurações gerais de Auth), desligue **Allow new users to sign up** para aceitar apenas contas existentes. O app também solicita que o Supabase não crie uma conta durante o login.
5. Em **Project Settings → API Keys** (ou **Connect**, conforme a versão do painel), copie a **Project URL** e a **publishable key** para `supabase-config.js`.
6. Abra o app e entre com seu e-mail. Se houver registros locais neste navegador, o app oferece copiá-los para a nuvem na primeira entrada.

Use apenas a publishable key no arquivo de configuração público. Nunca publique uma `sb_secret` ou `service_role`. As policies SQL da tabela são parte necessária da proteção; não remova RLS. O app também mantém uma cópia local como cache, mas a fonte de sincronização passa a ser a nuvem. O MVP salva um documento completo por usuário; para um único motorista, isso deixa a estrutura pequena e simples.

## 1. Objetivo

Criar uma aplicação para registrar turnos e despesas de um motorista de Uber e mostrar quanto sobrou depois dos custos. O sistema deve separar **faturamento**, **lucro operacional estimado** e **fluxo de caixa**, para que gastos pagos hoje e custos reservados para o futuro não sejam confundidos.

## 2. Usuário e premissas do MVP

- Um motorista e um veículo por conta.
- Valores em reais (R$), datas e horários locais.
- Lançamento manual, sem integração com a Uber ou banco nesta primeira versão.
- O motorista pode registrar um turno por vez; turnos podem atravessar a meia-noite.
- Custos são classificados para evitar contar combustível duas vezes: ou se lança o abastecimento como despesa direta do período, ou se usa custo por km estimado, nunca ambos no mesmo cálculo.

## 3. Navegação e telas

### 3.1 Visão geral (dashboard)

**Filtros:** período (hoje, semana, mês ou intervalo), veículo (preparado para expansão).

**Indicadores:**

- Faturamento bruto.
- Custos operacionais pagos.
- Provisões de custos do carro.
- Lucro líquido estimado.
- Horas online e km rodados.
- Lucro por hora e por km.

**Conteúdo:** gráfico de lucro por dia, tabela de turnos recentes e aviso de dados incompletos (por exemplo, turno sem km ou sem ganhos lançados). Não estimar lucro silenciosamente quando faltarem dados: exibir o indicador como incompleto.

### 3.2 Turnos

Lista de turnos com data, horário, km, faturamento, custos associados e lucro estimado. Ações: criar, editar, duplicar e excluir (com confirmação).

**Campos do turno:**

| Campo | Obrigatório | Observações |
|---|---|---|
| Data e hora de início | Sim | Data/hora local |
| Data e hora de fim | Sim | Deve ser posterior ao início |
| Hodômetro inicial (km) | Não | Inteiro ou decimal positivo |
| Hodômetro final (km) | Não | Se preenchido, deve ser ≥ inicial |
| Km do turno | Condicional | Calculado pela diferença dos hodômetros; pode ser informado manualmente se os hodômetros não forem usados |
| Ganhos de corridas | Sim | Valor recebido pelas corridas no turno |
| Gorjetas | Não | Valor recebido |
| Bônus / promoções | Não | Valor recebido |
| Ajustes | Não | Valor positivo ou negativo, com descrição |
| Observações | Não | Texto livre |

O total de ganhos pode ser editado somente se o usuário escolher a opção de informar um total consolidado; o app não deve somar esse total aos componentes detalhados.

### 3.3 Despesas

Lista com data, categoria, valor, forma de pagamento e vínculo opcional a um turno.

**Campos:** data, categoria, descrição, valor (R$), km/hodômetro opcional, turno vinculado opcional, forma de pagamento opcional, recorrência (não/recorrente) e observação.

**Categorias sugeridas:** combustível, pedágio, estacionamento, lavagem, alimentação durante o trabalho, manutenção, pneus, seguro, documentação, aluguel/financiamento e outros. Alimentação pessoal pode ser marcada como “não incluir no lucro operacional”, mas fica disponível no fluxo de caixa.

### 3.4 Veículo e custos

Cadastro inicial do veículo: apelido, modelo opcional, combustível, hodômetro atual e método de cálculo de combustível.

**Método de combustível (escolher um):**

1. **Despesas reais:** lançar abastecimentos e demais custos pagos. O lucro desconta os valores lançados no período.
2. **Estimativa por km:** informar consumo médio (km/L) e preço médio do combustível (R$/L). O sistema estima o custo de combustível dos km rodados. Abastecimentos podem ser registrados para controle de caixa, mas não entram de novo no lucro estimado.

Também permite cadastrar custos mensais fixos e a data de vigência: seguro, documentação, aluguel e outros. Manutenção e pneus podem ser tratados como despesa real ou como provisão por km (R$/km); cada categoria usa apenas um método no cálculo.

### 3.5 Relatórios

- Resumo por dia, semana e mês.
- Comparação entre períodos.
- Detalhe de ganhos e despesas por categoria.
- Exportação CSV.

## 4. Regras e cálculos

Todos os cálculos usam valores em centavos para evitar erros de arredondamento. Exibir moeda com duas casas decimais.

### 4.1 Ganhos

`ganhos_brutos = corridas + gorjetas + bônus + ajustes`

Se a opção “total consolidado” estiver ativa, usar o total informado em vez de somar os componentes.

### 4.2 Km e horas

`km_turno = hodômetro_final - hodômetro_inicial`, quando ambos estiverem preenchidos; caso contrário, usar km manual.

`horas_online = (fim - início) em minutos / 60`

Não aceitar duração zero ou negativa. Intervalos acima de 24 horas devem pedir revisão para evitar erro de preenchimento.

### 4.3 Custos variáveis e provisões

- **Despesa real:** soma de lançamentos incluídos no lucro, pela data da despesa ou pelo turno vinculado.
- **Combustível estimado:** `km do período / consumo (km/L) × preço médio (R$/L)`.
- **Provisão por km:** `km do período × taxa de provisão (R$/km)` para categorias como manutenção e pneus.
- **Custo fixo alocado:** `custo mensal × fração do mês coberta pelo período`. Para períodos parciais, a fração é dias cobertos / dias do mês. Mostrar essa alocação para o usuário.

Cada custo entra uma única vez. Se uma categoria estiver no método de despesa real, não aplicar provisão estimada para a mesma categoria no mesmo período.

### 4.4 Lucro e métricas

`custos_operacionais = despesas incluídas + combustível estimado + provisões por km + custos fixos alocados`

`lucro_liquido_estimado = ganhos_brutos - custos_operacionais`

`lucro_por_hora = lucro_liquido_estimado / horas_online`

`lucro_por_km = lucro_liquido_estimado / km rodados`

Se horas ou km forem zero ou estiverem ausentes, mostrar “—” para a métrica correspondente, sem dividir por zero.

### 4.5 Fluxo de caixa

O fluxo de caixa do período considera valores efetivamente recebidos e pagos:

`saldo_operacional_caixa = ganhos recebidos - despesas pagas`

Abastecimentos e custos fixos pagos entram aqui pela data de pagamento. Provisões estimadas não são pagamentos e não entram no fluxo de caixa. O relatório deve deixar clara essa diferença em relação ao lucro estimado.

## 5. Validações e comportamento

- Valores monetários não podem ser negativos, exceto ajustes, que exigem descrição.
- Km e consumo devem ser maiores que zero quando usados em fórmulas.
- Impedir hodômetro final menor que o inicial e alertar sobre sobreposição de turnos.
- Edição de um turno recalcula indicadores e relatórios associados.
- Exclusão pede confirmação e atualiza os totais.
- Mostrar estado vazio com ação clara para registrar o primeiro turno.
- Identificar dados estimados e despesas reais visualmente.

## 6. Fora do MVP

- Integração automática com Uber, bancos ou cartões.
- Suporte a múltiplos motoristas/veículos e compartilhamento de conta.
- Impostos e aconselhamento contábil.
- Previsão automática de manutenção, geolocalização e importação de recibos por imagem.

## 7. Critérios de aceite

1. O usuário registra, edita e consulta um turno com ganhos, duração e km.
2. O app calcula ganhos, custos, lucro, lucro/hora e lucro/km conforme as regras acima.
3. É possível lançar despesas reais e configurar estimativas sem duplicar uma categoria de custo.
4. O dashboard e os relatórios respeitam o período selecionado e distinguem lucro estimado de fluxo de caixa.
5. Campos incompletos ou inválidos geram orientação clara, sem apresentar métricas enganosas.
6. O relatório pode ser exportado em CSV.

## 8. Sequência sugerida de entrega

1. Cadastro do veículo e preferências de custo.
2. Registro e edição de turnos.
3. Registro de despesas.
4. Dashboard e relatórios com cálculos.
5. Exportação CSV e refinamento de validações.

## Instalar no celular

O site inclui um manifesto PWA, ícones e service worker. No Android, abra o endereço no Chrome e escolha **Instalar app** ou **Adicionar à tela inicial** no menu. No iPhone, abra no Safari, toque em **Compartilhar → Adicionar à Tela de Início**. O app instalado usa a mesma conta Supabase e precisa de conexão para autenticar e sincronizar.
