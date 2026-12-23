output "region" {
  value = var.region
}

output "cloudfront_url" {
  description = "사용자·k6 진입 주소"
  value       = "https://${aws_cloudfront_distribution.main.domain_name}"
}

output "cloudfront_distribution_id" {
  description = "프론트 배포 후 무효화(invalidation)에 쓴다"
  value       = aws_cloudfront_distribution.main.id
}

output "alb_url" {
  description = "보조 측정(k6 → ALB 직접). VPC 안에서만 닿는다"
  value       = "http://${aws_lb.app.dns_name}"
}

output "app_instance_ids" {
  description = "SSM 접속·배포 대상"
  value       = aws_instance.app[*].id
}

output "loadgen_instance_id" {
  value = one(aws_instance.loadgen[*].id)
}

output "rds_endpoint" {
  value = aws_db_instance.main.address
}

output "rds_master_secret_arn" {
  description = "마스터 비밀번호(Secrets Manager). 앱 계정을 만들 때만 쓴다"
  value       = aws_db_instance.main.master_user_secret[0].secret_arn
}

output "frontend_bucket" {
  value = aws_s3_bucket.frontend.bucket
}

output "artifacts_bucket" {
  value = aws_s3_bucket.artifacts.bucket
}

output "dashboard_url" {
  value = "https://${var.region}.console.aws.amazon.com/cloudwatch/home?region=${var.region}#dashboards/dashboard/${aws_cloudwatch_dashboard.main.dashboard_name}"
}

output "app_instance_ids_text" {
  description = "배포 스크립트용(공백 구분)"
  value       = join(" ", aws_instance.app[*].id)
}

output "app_private_ips_text" {
  description = "Prometheus 수집 대상(공백 구분)"
  value       = join(" ", aws_instance.app[*].private_ip)
}

output "monitoring_instance_id" {
  description = "Grafana 포트 포워딩 대상"
  value       = one(aws_instance.monitoring[*].id)
}

output "target_group_arn" {
  description = "배포 후 대상 헬스 확인"
  value       = aws_lb_target_group.app.arn
}
