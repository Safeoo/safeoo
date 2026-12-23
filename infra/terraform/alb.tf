# Internal ALB. 인터넷에 공개하지 않고 CloudFront VPC origin과 부하 발생기만 접근한다.
# 처음엔 앱 1대지만, 수평 확장 실험 때 부하 대상 주소를 바꾸지 않으려고 처음부터 둔다.

resource "aws_lb" "app" {
  name               = "${local.name}-alb"
  internal           = true
  load_balancer_type = "application"
  security_groups    = [aws_security_group.alb.id]
  subnets            = aws_subnet.private[*].id
}

resource "aws_lb_target_group" "app" {
  name                 = "${local.name}-app"
  port                 = 8080
  protocol             = "HTTP"
  vpc_id               = aws_vpc.main.id
  deregistration_delay = 30

  health_check {
    path                = "/actuator/health"
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }

  # 로그인 세션이 Tomcat 메모리에 있어서 2대일 때 같은 사용자를 같은 서버로 보낸다.
  # 유지 시간은 앱 세션 만료(8h)와 같게(ARCHITECTURE.md §9)
  stickiness {
    type            = "lb_cookie"
    cookie_duration = 28800
    enabled         = var.alb_stickiness
  }
}

resource "aws_lb_target_group_attachment" "app" {
  count = var.app_instance_count

  target_group_arn = aws_lb_target_group.app.arn
  target_id        = aws_instance.app[count.index].id
  port             = 8080
}

resource "aws_lb_listener" "http" {
  load_balancer_arn = aws_lb.app.arn
  port              = 80
  protocol          = "HTTP"

  default_action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.app.arn
  }
}

# 운영 화면 > 모니터링 탭: /grafana/* 는 모니터링 EC2의 Grafana(3000)로 보낸다.
# CloudFront도 /grafana/* 를 이 ALB로 보낸다(cloudfront.tf). Grafana는 로그인을 켜 둔다(infra/monitoring/docker-compose.ec2.yml).
resource "aws_lb_target_group" "grafana" {
  count = var.monitoring_enabled ? 1 : 0

  name                 = "${local.name}-grafana"
  port                 = 3000
  protocol             = "HTTP"
  vpc_id               = aws_vpc.main.id
  deregistration_delay = 10

  health_check {
    path                = "/grafana/api/health"
    matcher             = "200"
    interval            = 15
    healthy_threshold   = 2
    unhealthy_threshold = 3
  }
}

resource "aws_lb_target_group_attachment" "grafana" {
  count = var.monitoring_enabled ? 1 : 0

  target_group_arn = aws_lb_target_group.grafana[0].arn
  target_id        = aws_instance.monitoring[0].id
  port             = 3000
}

resource "aws_lb_listener_rule" "grafana" {
  count = var.monitoring_enabled ? 1 : 0

  listener_arn = aws_lb_listener.http.arn
  priority     = 10

  condition {
    path_pattern {
      values = ["/grafana", "/grafana/*"]
    }
  }

  action {
    type             = "forward"
    target_group_arn = aws_lb_target_group.grafana[0].arn
  }
}
