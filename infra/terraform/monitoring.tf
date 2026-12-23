# CloudWatch 대시보드 1개(ARCHITECTURE.md §6, LOADTEST_PLAN §5)와 예산 알림.
# 위에서 아래로 요청 경로 순서: CloudFront → ALB → 앱 EC2 → RDS → 부하 발생기

locals {
  app_ids     = aws_instance.app[*].id
  loadgen_ids = aws_instance.loadgen[*].id
  alb_dim     = aws_lb.app.arn_suffix
  tg_dim      = aws_lb_target_group.app.arn_suffix
  db_dim      = aws_db_instance.main.identifier
  cf_dim      = aws_cloudfront_distribution.main.id

  widget = {
    width  = 12
    height = 6
    period = 60
  }

  dashboard_widgets = [
    {
      title  = "CloudFront 요청 수"
      region = "us-east-1" # CloudFront 지표는 us-east-1에 쌓인다
      stat   = "Sum"
      metrics = [
        ["AWS/CloudFront", "Requests", "DistributionId", local.cf_dim, "Region", "Global"],
      ]
    },
    {
      title  = "CloudFront 오류율(%)·원본 지연(ms)"
      region = "us-east-1"
      stat   = "Average"
      metrics = [
        ["AWS/CloudFront", "5xxErrorRate", "DistributionId", local.cf_dim, "Region", "Global"],
        ["AWS/CloudFront", "4xxErrorRate", "DistributionId", local.cf_dim, "Region", "Global"],
        ["AWS/CloudFront", "OriginLatency", "DistributionId", local.cf_dim, "Region", "Global", { yAxis = "right" }],
      ]
    },
    {
      title  = "ALB 요청 수·5xx"
      region = var.region
      stat   = "Sum"
      metrics = [
        ["AWS/ApplicationELB", "RequestCount", "LoadBalancer", local.alb_dim],
        ["AWS/ApplicationELB", "HTTPCode_Target_5XX_Count", "LoadBalancer", local.alb_dim, { yAxis = "right" }],
      ]
    },
    {
      title  = "ALB 백엔드 응답 시간(초): 평균·p95"
      region = var.region
      stat   = "Average"
      metrics = [
        ["AWS/ApplicationELB", "TargetResponseTime", "LoadBalancer", local.alb_dim, { label = "평균" }],
        ["AWS/ApplicationELB", "TargetResponseTime", "LoadBalancer", local.alb_dim, { stat = "p95", label = "p95" }],
      ]
    },
    {
      title   = "앱 EC2 CPU(%)"
      region  = var.region
      stat    = "Average"
      metrics = [for id in local.app_ids : ["AWS/EC2", "CPUUtilization", "InstanceId", id]]
    },
    {
      title   = "앱 EC2 메모리(%)"
      region  = var.region
      stat    = "Average"
      metrics = [for id in local.app_ids : ["CWAgent", "mem_used_percent", "InstanceId", id]]
    },
    {
      title  = "RDS CPU(%)·커넥션 수"
      region = var.region
      stat   = "Average"
      metrics = [
        ["AWS/RDS", "CPUUtilization", "DBInstanceIdentifier", local.db_dim],
        ["AWS/RDS", "DatabaseConnections", "DBInstanceIdentifier", local.db_dim, { yAxis = "right" }],
      ]
    },
    {
      title  = "RDS 여유 메모리(byte)·읽기 IOPS"
      region = var.region
      stat   = "Average"
      metrics = [
        ["AWS/RDS", "FreeableMemory", "DBInstanceIdentifier", local.db_dim],
        ["AWS/RDS", "ReadIOPS", "DBInstanceIdentifier", local.db_dim, { yAxis = "right" }],
      ]
    },
    {
      title   = "ALB 대상별 요청 수(수평 확장 시 분산 확인)"
      region  = var.region
      stat    = "Sum"
      metrics = [["AWS/ApplicationELB", "RequestCountPerTarget", "TargetGroup", local.tg_dim, "LoadBalancer", local.alb_dim]]
    },
    {
      title  = "부하 발생기 CPU·메모리(%)"
      region = var.region
      stat   = "Average"
      metrics = concat(
        [for id in local.loadgen_ids : ["AWS/EC2", "CPUUtilization", "InstanceId", id, { label = "CPU" }]],
        [for id in local.loadgen_ids : ["CWAgent", "mem_used_percent", "InstanceId", id, { label = "메모리" }]],
      )
    },
  ]
}

resource "aws_cloudwatch_dashboard" "main" {
  dashboard_name = "${local.name}-loadtest"

  dashboard_body = jsonencode({
    widgets = [
      for i, w in local.dashboard_widgets : {
        type   = "metric"
        x      = (i % 2) * local.widget.width
        y      = floor(i / 2) * local.widget.height
        width  = local.widget.width
        height = local.widget.height
        properties = {
          title   = w.title
          region  = w.region
          stat    = w.stat
          period  = local.widget.period
          view    = "timeSeries"
          metrics = w.metrics
        }
      }
    ]
  })
}

# 비용 상한이 아니라 알림이다. 넘어도 리소스가 멈추지 않으므로 끝나면 destroy한다(ARCHITECTURE.md §7)
resource "aws_budgets_budget" "monthly" {
  count = var.budget_email == "" ? 0 : 1

  name         = "${local.name}-monthly"
  budget_type  = "COST"
  limit_amount = tostring(var.budget_limit_usd)
  limit_unit   = "USD"
  time_unit    = "MONTHLY"

  dynamic "notification" {
    for_each = [50, 100]
    content {
      comparison_operator        = "GREATER_THAN"
      threshold                  = notification.value
      threshold_type             = "PERCENTAGE"
      notification_type          = "ACTUAL"
      subscriber_email_addresses = [var.budget_email]
    }
  }
}
