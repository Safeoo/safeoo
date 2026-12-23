# 앱 EC2(1~2대)와 부하 발생기 EC2. 둘 다 Amazon Linux 2023, public 서브넷, SSH 없이 SSM으로 접속.

data "aws_ssm_parameter" "al2023" {
  name = "/aws/service/ami-amazon-linux-latest/al2023-ami-kernel-default-x86_64"
}

locals {
  agent_config = file("${path.module}/../cloudwatch/agent-config.json")
}

# 1번은 AZ a, 2번은 AZ c. 적재(배치)는 1번에서만 켠다(ARCHITECTURE.md §2 배치 실행 위치)
resource "aws_instance" "app" {
  count = var.app_instance_count

  ami                    = data.aws_ssm_parameter.al2023.value
  instance_type          = var.app_instance_type
  subnet_id              = aws_subnet.public[count.index].id
  vpc_security_group_ids = [aws_security_group.app.id]
  iam_instance_profile   = aws_iam_instance_profile.app.name
  monitoring             = var.detailed_monitoring

  root_block_device {
    volume_type = "gp3"
    volume_size = 20
  }

  metadata_options {
    http_tokens = "required"
  }

  user_data = templatefile("${path.module}/templates/app-user-data.sh.tftpl", {
    region       = var.region
    project      = local.name
    db_host      = aws_db_instance.main.address
    jar_s3_uri   = "s3://${aws_s3_bucket.artifacts.bucket}/app/safeoo.jar"
    jvm_heap     = var.app_jvm_heap
    ingest_cron  = count.index == 0 ? var.ingest_cron : "-"
    agent_config = local.agent_config
  })
  user_data_replace_on_change = true

  # AMI가 새로 나와도 인스턴스를 바꾸지 않는다(측정 도중 환경이 바뀌지 않게)
  lifecycle {
    ignore_changes = [ami]
  }

  tags = { Name = "${local.name}-app-${count.index + 1}" }
}

resource "aws_instance" "loadgen" {
  count = var.loadgen_enabled ? 1 : 0

  ami                    = data.aws_ssm_parameter.al2023.value
  instance_type          = var.loadgen_instance_type
  subnet_id              = aws_subnet.public[1].id
  vpc_security_group_ids = [aws_security_group.loadgen.id]
  iam_instance_profile   = aws_iam_instance_profile.loadgen.name
  monitoring             = var.detailed_monitoring

  root_block_device {
    volume_type = "gp3"
    volume_size = 20
  }

  metadata_options {
    http_tokens = "required"
  }

  user_data = templatefile("${path.module}/templates/loadgen-user-data.sh.tftpl", {
    region         = var.region
    artifacts      = aws_s3_bucket.artifacts.bucket
    cloudfront_url = "https://${aws_cloudfront_distribution.main.domain_name}"
    alb_url        = "http://${aws_lb.app.dns_name}"
    agent_config   = local.agent_config
  })
  user_data_replace_on_change = true

  lifecycle {
    ignore_changes = [ami]
  }

  tags = { Name = "${local.name}-loadgen" }
}

# Prometheus·Grafana(infra/monitoring). 구성 파일과 컨테이너 실행은 infra/scripts/deploy-monitoring.sh가 한다.
# 측정 대상과 자원을 나누려고 앱·부하 발생기와 따로 둔다.
resource "aws_instance" "monitoring" {
  count = var.monitoring_enabled ? 1 : 0

  ami                    = data.aws_ssm_parameter.al2023.value
  instance_type          = var.monitoring_instance_type
  subnet_id              = aws_subnet.public[0].id
  vpc_security_group_ids = [aws_security_group.monitoring.id]
  iam_instance_profile   = aws_iam_instance_profile.monitoring.name

  root_block_device {
    volume_type = "gp3"
    volume_size = 20
  }

  # 컨테이너(Grafana) 안에서도 IAM 역할 자격 증명을 받으려면 IMDSv2 홉 제한이 2 이상이어야 한다
  metadata_options {
    http_tokens                 = "required"
    http_put_response_hop_limit = 2
  }

  user_data                   = file("${path.module}/templates/monitoring-user-data.sh")
  user_data_replace_on_change = true

  lifecycle {
    ignore_changes = [ami]
  }

  tags = { Name = "${local.name}-monitoring" }
}
