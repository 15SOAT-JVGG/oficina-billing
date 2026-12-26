# Mercado Pago: webhook assinado e reconciliação periódica

A cobrança usa a API de Orders com QR dinâmico (15SOAT-JVGG/oficina-app#115). As fontes oficiais divergem
sobre a notificação de QR: a [página de notificações](https://www.mercadopago.com.br/developers/pt/docs/qr-code/notifications)
manda validar o `x-signature`, e os SDKs oficiais
([Java](https://github.com/mercadopago/sdk-java/blob/HEAD/guides/webhooks.md),
[Node](https://github.com/mercadopago/sdk-nodejs/blob/HEAD/docs/webhooks.md)) dizem que notificações de QR
não são assinadas. O webhook recusa tudo que não tenha assinatura válida, e um worker consulta
`GET /v1/orders/{id}` de cada cobrança pendente a cada 60 segundos. Assim o pagamento é reconhecido nos
dois casos, sem aceitar notificação não autenticada.

No sandbox, em 26/12/2026, a notificação de um pagamento real por QR chegou assinada e passou na validação, como diz
a página de notificações. A reconciliação continua necessária: três pagamentos anteriores não geraram notificação
porque só o modo de produção do webhook estava configurado, e foi ela que os confirmou.

## Considered Options

**Aceitar notificação sem assinatura, já que a API é consultada depois.** Rejeitada: contraria o critério de
aceite e deixa qualquer um provocar chamadas à API.

**Depender só do webhook.** Rejeitada: se o SDK estiver certo, nenhum pagamento seria confirmado; e uma
notificação perdida prenderia a entrega.

## Consequences

- Webhook e worker usam o mesmo caso de uso. Só a order consultada decide, com referência, valor, moeda e
  valor pago conferidos; divergência fica pendente e vai para o log de erro.
- Erro e timeout são falha técnica e nunca recusa. Status não documentado para QR não decide nada.
- Order `expired` ou `canceled` dá lugar a outra, com chave de idempotência nova e novo e-mail.
- A order reemitida repete a `external_reference`, que a spec #106 fixa como o id da cobrança. A doc de QR pede
  valor único por order; confirmar no sandbox se a API recusa a repetição.
- `PaymentReconciliationService` grava em mais de uma transação, para nenhuma ficar aberta durante o HTTP.
- A chave de idempotência do Mercado Pago vale 24 horas. Se a resposta da criação se perder e a nova tentativa
  só acontecer depois disso, pode surgir uma segunda order com a mesma `external_reference`; só a registrada
  é acompanhada.
- O `ts` da assinatura não limita a idade da notificação, porque repetir uma antiga não muda nada.
