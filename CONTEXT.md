# Billing

Serviço que detém o catálogo de serviços e peças da oficina com os seus preços e o orçamento inicial
com snapshot dos itens solicitados. Também envia o orçamento por e-mail e registra a decisão única do
cliente, cobra a Ordem de Serviço concluída pelo Mercado Pago e confirma o pagamento.

## Language

### Catálogo

**Catálogo**:
O conjunto de serviços e peças que a oficina oferece, cada um com o seu preço de referência. É
mantido pelo ADMIN e consultado pelo MECHANIC.
_Avoid_: tabela de preços, cadastro

**Serviço** (`ServiceItem`):
Mão de obra oferecida pela oficina, com preço base e duração estimada em minutos. Pode estar ativo ou
inativo; inativar não apaga o registro.
_Avoid_: service, item de serviço, mão de obra (como entidade)

**Peça** (`Part`):
Item físico do catálogo aplicado em uma Ordem de Serviço, com preço unitário e unidade de medida.
Classifica-se em peça propriamente dita ou insumo.
_Avoid_: produto, material, estoque

**Insumo** (`PartType.SUPPLY`):
Peça de consumo não individualizável (óleo, graxa, fluido). É o outro valor de `PartType`, ao lado de
`PART`.
_Avoid_: consumível, suprimento

**Preço base** (`basePrice`):
Valor de referência de um serviço no catálogo, no momento da consulta.
_Avoid_: valor, custo

**Preço unitário** (`unitPrice`):
Valor de referência de uma unidade de uma peça no catálogo, no momento da consulta.
_Avoid_: preço, valor

**Unidade** (`unit`):
Como a peça é contada no catálogo e no orçamento: `UN`, `L`, `CX` e afins. Texto livre curto.

**Ativo** (`active`):
Estado de um serviço que pode ser oferecido em novos orçamentos. Um serviço inativo permanece no
catálogo para histórico.
_Avoid_: habilitado, visível

### Orçamento

**Orçamento** (`Estimate`):
Snapshot inicial de serviços e peças solicitados na abertura da Ordem de Serviço, com preços e
descrições do catálogo no momento do processamento. Uma abertura sem itens não cria orçamento. O
orçamento inicial ainda não inclui validade, token ou decisão do cliente.
_Avoid_: cotação, proposta

**Item do orçamento** (`EstimateItem`):
Cópia imutável de um serviço ou peça do catálogo, incluindo referência, descrição, quantidade e preço
unitário. Não acompanha alterações futuras do catálogo.
_Avoid_: item de OS, produto precificado

**Decisão do orçamento** (`EstimateDecision`):
Escolha única do cliente ou operador para aprovar ou rejeitar o orçamento após a notificação enviada.
_Avoid_: aceite, confirmação

**Cobrança** (`PaymentCharge`):
Registro único do valor final de uma Ordem de Serviço, criado após a conclusão da execução. A tentativa
de pagamento fica pendente até uma confirmação positiva do gateway.
_Avoid_: fatura, invoice

**Pagamento confirmado** (`payment.confirmed`):
Evento publicado pelo Billing somente após uma aprovação explícita do gateway; a OS usa esse evento para
liberar a entrega.
_Avoid_: retorno do navegador, pagamento iniciado

**Order** (`PaymentOrder`):
Pedido de pagamento que o Mercado Pago mantém para uma cobrança, com o QR que o cliente lê. Se expira sem
pagamento, a cobrança continua pendente e ganha outra order.
_Avoid_: ordem, Ordem de Serviço, pedido

**Reconciliação**:
Consulta periódica à order de cada cobrança pendente, para reconhecer o pagamento mesmo sem notificação.
_Avoid_: polling, sincronização

**Token de decisão** (`EstimateDecisionToken`):
UUID aleatório e ação assinados com chave HMAC dedicada ao Billing; tem validade de sete dias e pode
ser consumido uma única vez.

### Fronteiras

**Saldo de estoque**:
Quantidade disponível de uma peça. **Não pertence ao Billing**: é do Execution, assim como reserva,
mínimo de estoque e alerta de estoque baixo. O Billing conhece a peça e o seu preço, nunca quantos
há dela.
_Avoid_: qualquer campo de quantidade em `Part`

**Snapshot de preço**:
Cópia do preço do catálogo feita no instante em que um orçamento é emitido, para que uma alteração
posterior no catálogo não altere orçamentos já emitidos. É um conceito do orçamento, não do catálogo;
está aqui só para deixar claro que **alterar preço no catálogo não tem efeito retroativo**.
