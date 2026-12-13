locals {
  topic_name   = "oficina-billing-events-${var.environment}.fifo"
  queue_name   = "billing-events-${var.environment}.fifo"
  payment_name = "billing-payment-events-${var.environment}.fifo"
  event_subscriptions = merge(
    var.os_topic_arn == "" ? {} : { os = {
      arn    = var.os_topic_arn
      filter = ["work-order.opened", "work-order.estimate-submission-requested"]
    } },
    var.execution_topic_arn == "" ? {} : { execution = {
      arn    = var.execution_topic_arn
      filter = ["parts.reserved", "parts.reservation-failed"]
    } }
  )
  payment_subscriptions = var.execution_topic_arn == "" ? {} : { execution = {
    arn    = var.execution_topic_arn
    filter = ["execution.completed"]
  } }
}

data "aws_caller_identity" "current" {}
data "aws_partition" "current" {}

resource "aws_sns_topic" "events" {
  name                        = local.topic_name
  fifo_topic                  = true
  content_based_deduplication = false
}

resource "aws_sns_topic_policy" "events" {
  arn = aws_sns_topic.events.arn
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "DenyInsecureTransport"
      Effect    = "Deny"
      Principal = "*"
      Action    = "sns:Publish"
      Resource  = aws_sns_topic.events.arn
      Condition = { Bool = { "aws:SecureTransport" = "false" } }
    }]
  })
}

resource "aws_sqs_queue" "events_dlq" {
  name                        = replace(local.queue_name, ".fifo", "-dlq.fifo")
  fifo_queue                  = true
  content_based_deduplication = false
  message_retention_seconds   = 1209600
  sqs_managed_sse_enabled     = true
  fifo_throughput_limit       = "perQueue"
  redrive_allow_policy = jsonencode({
    redrivePermission = "byQueue"
    sourceQueueArns   = ["arn:${data.aws_partition.current.partition}:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.queue_name}"]
  })
}

resource "aws_sqs_queue" "events" {
  name                        = local.queue_name
  fifo_queue                  = true
  content_based_deduplication = false
  message_retention_seconds   = 345600
  receive_wait_time_seconds   = 20
  visibility_timeout_seconds  = 120
  sqs_managed_sse_enabled     = true
  fifo_throughput_limit       = "perQueue"
  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.events_dlq.arn
    maxReceiveCount     = 5
  })
}

resource "aws_sqs_queue" "payment_dlq" {
  name                        = replace(local.payment_name, ".fifo", "-dlq.fifo")
  fifo_queue                  = true
  content_based_deduplication = false
  message_retention_seconds   = 1209600
  sqs_managed_sse_enabled     = true
  fifo_throughput_limit       = "perQueue"
  redrive_allow_policy = jsonencode({
    redrivePermission = "byQueue"
    sourceQueueArns   = ["arn:${data.aws_partition.current.partition}:sqs:${var.aws_region}:${data.aws_caller_identity.current.account_id}:${local.payment_name}"]
  })
}

resource "aws_sqs_queue" "payment" {
  name                        = local.payment_name
  fifo_queue                  = true
  content_based_deduplication = false
  message_retention_seconds   = 345600
  receive_wait_time_seconds   = 20
  visibility_timeout_seconds  = 120
  sqs_managed_sse_enabled     = true
  fifo_throughput_limit       = "perQueue"
  redrive_policy = jsonencode({
    deadLetterTargetArn = aws_sqs_queue.payment_dlq.arn
    maxReceiveCount     = 5
  })
}

resource "aws_sns_topic_subscription" "events" {
  for_each             = local.event_subscriptions
  topic_arn            = each.value.arn
  protocol             = "sqs"
  endpoint             = aws_sqs_queue.events.arn
  raw_message_delivery = true
  filter_policy_scope  = "MessageBody"
  filter_policy        = jsonencode({ type = each.value.filter })
  depends_on           = [aws_sqs_queue_policy.events]
}

resource "aws_sns_topic_subscription" "payment" {
  for_each             = local.payment_subscriptions
  topic_arn            = each.value.arn
  protocol             = "sqs"
  endpoint             = aws_sqs_queue.payment.arn
  raw_message_delivery = true
  filter_policy_scope  = "MessageBody"
  filter_policy        = jsonencode({ type = each.value.filter })
  depends_on           = [aws_sqs_queue_policy.payment]
}

resource "aws_sqs_queue_policy" "events" {
  for_each  = length(local.event_subscriptions) == 0 ? {} : { events = true }
  queue_url = aws_sqs_queue.events.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "AllowTopicSubscriptions"
      Effect    = "Allow"
      Principal = { Service = "sns.amazonaws.com" }
      Action    = "sqs:SendMessage"
      Resource  = aws_sqs_queue.events.arn
      Condition = {
        ArnEquals    = { "aws:SourceArn" = [for subscription in local.event_subscriptions : subscription.arn] }
        StringEquals = { "aws:SourceAccount" = data.aws_caller_identity.current.account_id }
      }
    }]
  })
}

resource "aws_sqs_queue_policy" "payment" {
  for_each  = length(local.payment_subscriptions) == 0 ? {} : { payment = true }
  queue_url = aws_sqs_queue.payment.id
  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [{
      Sid       = "AllowTopicSubscriptions"
      Effect    = "Allow"
      Principal = { Service = "sns.amazonaws.com" }
      Action    = "sqs:SendMessage"
      Resource  = aws_sqs_queue.payment.arn
      Condition = {
        ArnEquals    = { "aws:SourceArn" = [for subscription in local.payment_subscriptions : subscription.arn] }
        StringEquals = { "aws:SourceAccount" = data.aws_caller_identity.current.account_id }
      }
    }]
  })
}

resource "aws_cloudwatch_metric_alarm" "events_dlq" {
  alarm_name          = "${local.queue_name}-dlq-nonempty"
  alarm_description   = "A DLQ contém eventos que precisam de análise antes de redrive."
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateNumberOfMessagesVisible"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 1
  threshold           = 0
  comparison_operator = "GreaterThanThreshold"
  dimensions          = { QueueName = aws_sqs_queue.events_dlq.name }
}

resource "aws_cloudwatch_metric_alarm" "payment_dlq" {
  alarm_name          = "${local.payment_name}-dlq-nonempty"
  alarm_description   = "A DLQ contém eventos que precisam de análise antes de redrive."
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateNumberOfMessagesVisible"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 1
  threshold           = 0
  comparison_operator = "GreaterThanThreshold"
  dimensions          = { QueueName = aws_sqs_queue.payment_dlq.name }
}

resource "aws_cloudwatch_metric_alarm" "events_age" {
  alarm_name          = "${local.queue_name}-oldest-message-age"
  alarm_description   = "A idade do evento mais antigo ultrapassou cinco minutos."
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateAgeOfOldestMessage"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 5
  threshold           = 300
  comparison_operator = "GreaterThanThreshold"
  dimensions          = { QueueName = aws_sqs_queue.events.name }
}

resource "aws_cloudwatch_metric_alarm" "payment_age" {
  alarm_name          = "${local.payment_name}-oldest-message-age"
  alarm_description   = "A idade do evento mais antigo ultrapassou cinco minutos."
  namespace           = "AWS/SQS"
  metric_name         = "ApproximateAgeOfOldestMessage"
  statistic           = "Maximum"
  period              = 60
  evaluation_periods  = 5
  threshold           = 300
  comparison_operator = "GreaterThanThreshold"
  dimensions          = { QueueName = aws_sqs_queue.payment.name }
}
