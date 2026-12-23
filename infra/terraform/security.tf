# 보안 그룹(ARCHITECTURE.md §4). SSH는 열지 않고 SSM Session Manager로 접속한다.
#   ALB  ← CloudFront VPC origin :80, 부하 발생기 :80(보조 측정)
#   앱   ← ALB :8080
#   RDS  ← 앱 :5432

resource "aws_security_group" "alb" {
  name        = "${local.name}-alb"
  description = "Internal ALB"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${local.name}-alb" }
}

resource "aws_security_group" "app" {
  name        = "${local.name}-app"
  description = "App EC2"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${local.name}-app" }
}

resource "aws_security_group" "rds" {
  name        = "${local.name}-rds"
  description = "RDS PostgreSQL"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${local.name}-rds" }
}

resource "aws_security_group" "loadgen" {
  name        = "${local.name}-loadgen"
  description = "k6 load generator"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${local.name}-loadgen" }
}

# CloudFront는 VPC origin을 만들 때 이 VPC에 보안 그룹을 만든다. 그 그룹에서 오는 요청만 ALB가 받는다.
data "aws_security_group" "cloudfront_vpc_origin" {
  vpc_id = aws_vpc.main.id

  filter {
    name   = "group-name"
    values = ["CloudFront-VPCOrigins-Service-SG"]
  }

  depends_on = [aws_cloudfront_vpc_origin.alb]
}

resource "aws_vpc_security_group_ingress_rule" "alb_from_cloudfront" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = data.aws_security_group.cloudfront_vpc_origin.id
  ip_protocol                  = "tcp"
  from_port                    = 80
  to_port                      = 80
  description                  = "CloudFront VPC origin"
}

resource "aws_vpc_security_group_ingress_rule" "alb_from_loadgen" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.loadgen.id
  ip_protocol                  = "tcp"
  from_port                    = 80
  to_port                      = 80
  description                  = "k6 direct (LOADTEST_PLAN 5.1)"
}

resource "aws_vpc_security_group_egress_rule" "alb_to_app" {
  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.app.id
  ip_protocol                  = "tcp"
  from_port                    = 8080
  to_port                      = 8080
  description                  = "App"
}

resource "aws_vpc_security_group_ingress_rule" "app_from_alb" {
  security_group_id            = aws_security_group.app.id
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = 8080
  to_port                      = 8080
  description                  = "ALB"
}

# 모니터링 EC2의 Prometheus가 앱 지표(/actuator/prometheus)를 VPC 안에서 직접 수집한다
resource "aws_vpc_security_group_ingress_rule" "app_from_monitoring" {
  count = var.monitoring_enabled ? 1 : 0

  security_group_id            = aws_security_group.app.id
  referenced_security_group_id = aws_security_group.monitoring.id
  ip_protocol                  = "tcp"
  from_port                    = 8080
  to_port                      = 8080
  description                  = "Prometheus"
}

# 앱: 패키지 설치, SSM, S3(jar), Parameter Store, CloudWatch, RDS
resource "aws_vpc_security_group_egress_rule" "app_all" {
  security_group_id = aws_security_group.app.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
  description       = "Outbound"
}

resource "aws_vpc_security_group_ingress_rule" "rds_from_app" {
  security_group_id            = aws_security_group.rds.id
  referenced_security_group_id = aws_security_group.app.id
  ip_protocol                  = "tcp"
  from_port                    = 5432
  to_port                      = 5432
  description                  = "App"
}

# 부하 발생기: CloudFront(인터넷), ALB, 패키지 설치, SSM
resource "aws_vpc_security_group_egress_rule" "loadgen_all" {
  security_group_id = aws_security_group.loadgen.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
  description       = "Outbound"
}

# 모니터링: ALB에서 오는 Grafana(3000)만 받는다(운영 화면 > 모니터링 탭). Prometheus(9090)는 포트 포워딩으로만 연다.
# 나가는 쪽은 앱 수집, CloudWatch API, 이미지·패키지 설치, SSM
resource "aws_security_group" "monitoring" {
  name        = "${local.name}-monitoring"
  description = "Prometheus and Grafana"
  vpc_id      = aws_vpc.main.id

  tags = { Name = "${local.name}-monitoring" }
}

resource "aws_vpc_security_group_egress_rule" "monitoring_all" {
  security_group_id = aws_security_group.monitoring.id
  cidr_ipv4         = "0.0.0.0/0"
  ip_protocol       = "-1"
  description       = "Outbound"
}

# 운영 화면 > 모니터링 탭: ALB → 모니터링 EC2의 Grafana
resource "aws_vpc_security_group_egress_rule" "alb_to_grafana" {
  count = var.monitoring_enabled ? 1 : 0

  security_group_id            = aws_security_group.alb.id
  referenced_security_group_id = aws_security_group.monitoring.id
  ip_protocol                  = "tcp"
  from_port                    = 3000
  to_port                      = 3000
  description                  = "Grafana"
}

resource "aws_vpc_security_group_ingress_rule" "monitoring_from_alb" {
  count = var.monitoring_enabled ? 1 : 0

  security_group_id            = aws_security_group.monitoring.id
  referenced_security_group_id = aws_security_group.alb.id
  ip_protocol                  = "tcp"
  from_port                    = 3000
  to_port                      = 3000
  description                  = "ALB (Grafana)"
}
