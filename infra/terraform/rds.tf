# RDS PostgreSQL, Single-AZ(ARCHITECTURE.md §2, §8).
# 마스터 비밀번호는 RDS가 Secrets Manager에 만들고 관리한다(state에 남지 않음).
# 앱은 마스터가 아니라 전용 계정(safeoo_app)을 쓴다. 계정 생성은 배포 절차에서 한 번 한다(README).

locals {
  db_major = split(".", var.db_engine_version)[0]
}

resource "aws_db_subnet_group" "main" {
  name       = "${local.name}-db"
  subnet_ids = aws_subnet.private[*].id
}

resource "aws_db_parameter_group" "main" {
  name   = "${local.name}-pg${local.db_major}"
  family = "postgres${local.db_major}"

  # 쿼리별 실행 시간(LOADTEST_PLAN §5). 재시작이 필요한 값이라 생성 때 적용된다
  parameter {
    name         = "shared_preload_libraries"
    value        = "pg_stat_statements"
    apply_method = "pending-reboot"
  }

  # 느린 쿼리 로그(ms)
  parameter {
    name  = "log_min_duration_statement"
    value = "200"
  }

  # 로컬 Docker와 같이 KST(PROJECT_SPEC §7)
  parameter {
    name  = "timezone"
    value = "Asia/Seoul"
  }
}

resource "aws_db_instance" "main" {
  identifier     = "${local.name}-db"
  engine         = "postgres"
  engine_version = var.db_engine_version
  instance_class = var.db_instance_class

  allocated_storage = var.db_allocated_storage
  storage_type      = "gp3"

  # 스냅샷에서 복원하면 DB 이름·마스터 계정은 스냅샷 것을 쓴다
  snapshot_identifier         = var.db_snapshot_identifier
  db_name                     = var.db_snapshot_identifier == null ? "safeoo" : null
  username                    = var.db_snapshot_identifier == null ? "safeoo_admin" : null
  manage_master_user_password = true

  multi_az               = var.db_multi_az
  db_subnet_group_name   = aws_db_subnet_group.main.name
  vpc_security_group_ids = [aws_security_group.rds.id]
  parameter_group_name   = aws_db_parameter_group.main.name
  publicly_accessible    = false

  # 대기 이벤트(Database Insights 기본 등급, 7일 보관)
  performance_insights_enabled          = true
  performance_insights_retention_period = 7
  database_insights_mode                = "standard"

  # 테스트용: 자동 백업 없음, 바로 적용, 삭제 보호 없음
  backup_retention_period   = 0
  apply_immediately         = true
  deletion_protection       = false
  skip_final_snapshot       = !var.db_final_snapshot
  final_snapshot_identifier = var.db_final_snapshot ? var.db_final_snapshot_name : null
}
