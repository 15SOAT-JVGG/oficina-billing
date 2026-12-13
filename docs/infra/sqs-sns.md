# Mensageria AWS do Billing

O Terraform desta pasta mantém o tópico SNS FIFO de saída, uma fila SQS FIFO de eventos e uma fila SQS FIFO dedicada a pagamentos, cada uma com sua DLQ. As filas recebem eventos de OS e Execution com filtros pelo campo `type` do envelope.

O state é isolado em `oficina-billing/<ambiente>/messaging/terraform.tfstate`. Use o workflow manual `SQS/SNS Terraform` em `homolog`. A primeira aplicação pode deixar assinaturas pendentes até os tópicos dos outros serviços existirem; configure as variáveis do Environment `homolog` `OS_EVENTS_SNS_TOPIC_ARN` e `EXECUTION_EVENTS_SNS_TOPIC_ARN` e rode `apply` novamente.

As filas retêm mensagens por quatro dias; as DLQs, por 14 dias. Long polling é de 20 s, visibility timeout de 120 s, e mensagens não processadas cinco vezes vão para a DLQ. Alarmes CloudWatch acompanham fila antiga e DLQs, sem notificação externa configurada. O redrive deve ser operacionalmente validado antes de repetir eventos antigos.

Os pods usam a `LabRole` compartilhada do Learner Lab. Esse acesso não isola permissões entre serviços; a configuração do cluster e a simulação IAM documentam essa limitação.
