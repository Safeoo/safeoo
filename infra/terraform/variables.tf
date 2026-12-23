variable "region" {
  description = "리전. 사용자가 국내라 서울 단일(ARCHITECTURE.md §4)"
  type        = string
  default     = "ap-northeast-2"
}

variable "project" {
  description = "리소스 이름 앞에 붙는 이름"
  type        = string
  default     = "safeoo"
}

# ---------- 앱 EC2 ----------

variable "app_instance_type" {
  description = "앱 EC2 유형. 비버스트형(ARCHITECTURE.md §2)"
  type        = string
  default     = "c6i.large"
}

variable "app_instance_count" {
  description = "앱 EC2 대수. 1대로 시작하고, EC2가 병목일 때만 2대로 늘린다(수평 확장 실험)"
  type        = number
  default     = 1

  validation {
    condition     = var.app_instance_count >= 1 && var.app_instance_count <= 2
    error_message = "앱 EC2는 1대 또는 2대만 쓴다(public 서브넷이 AZ마다 하나)."
  }
}

variable "app_jvm_heap" {
  description = "JVM 힙(-Xms/-Xmx). c6i.large 4GB 중 OS·Agent 여유를 남긴다"
  type        = string
  default     = "2g"
}

variable "ingest_cron" {
  description = "1번 EC2의 적재 주기(Spring cron). 기본 측정 중에는 '-'로 끈다(LOADTEST_PLAN §7). 2번 EC2는 항상 '-'"
  type        = string
  default     = "-"
}

# ---------- 부하 발생기 ----------

variable "loadgen_enabled" {
  description = "부하 발생기 EC2를 만들지 여부. 배포·적재 작업 중에는 false로 두면 비용이 준다"
  type        = bool
  default     = true
}

variable "loadgen_instance_type" {
  description = "부하 발생기 유형. VU 수백 개를 12분 동안 계속 돌리므로 비버스트형"
  type        = string
  default     = "c6i.large"
}

# ---------- 모니터링 ----------

variable "monitoring_enabled" {
  description = "Prometheus·Grafana를 띄울 모니터링 EC2를 만들지 여부(infra/monitoring)"
  type        = bool
  default     = true
}

variable "monitoring_instance_type" {
  description = "모니터링 EC2 유형. 측정 대상이 아니라 버스트형도 된다. Jenkins를 함께 올리면 t3.medium 이상"
  type        = string
  default     = "t3.small"
}

# ---------- RDS ----------

variable "db_instance_class" {
  description = "RDS 인스턴스 클래스"
  type        = string
  default     = "db.m7g.large"
}

variable "db_engine_version" {
  description = "PostgreSQL 버전. 로컬과 같은 18. RDS가 지원하지 않으면 17로 바꾸고 결과에 적는다(ARCHITECTURE.md §12)"
  type        = string
  default     = "18"
}

variable "db_allocated_storage" {
  description = "RDS gp3 용량(GB)"
  type        = number
  default     = 50
}

variable "db_multi_az" {
  description = "RDS Multi-AZ. 기본 측정은 false. 원래 설계 검증(ARCHITECTURE.md §10) 때만 true"
  type        = bool
  default     = false
}

variable "db_snapshot_identifier" {
  description = "이 스냅샷에서 RDS를 복원한다. 100만 건을 다시 적재하지 않으려고 쓴다. null이면 빈 DB"
  type        = string
  default     = null
}

variable "db_final_snapshot" {
  description = "destroy 때 최종 스냅샷을 남길지 여부"
  type        = bool
  default     = false
}

variable "db_final_snapshot_name" {
  description = "최종 스냅샷 이름. 같은 이름이 이미 있으면 destroy가 실패하므로 바꿔 가며 쓴다"
  type        = string
  default     = "safeoo-load-final"
}

# ---------- 기타 ----------

variable "detailed_monitoring" {
  description = "EC2 세부 모니터링(1분 단위). 테스트하는 동안만 켠다"
  type        = bool
  default     = true
}

variable "alb_stickiness" {
  description = "ALB 스티키 세션. 로그인 세션이 Tomcat 메모리에 있어 2대일 때 필요(ARCHITECTURE.md §9)"
  type        = bool
  default     = true
}

variable "cloudfront_extra_metrics" {
  description = "CloudFront 추가 지표(OriginLatency 등). 소액 과금"
  type        = bool
  default     = true
}

variable "budget_email" {
  description = "AWS Budgets 알림 받을 주소. 비우면 Budgets를 만들지 않는다"
  type        = string
  default     = ""
}

variable "budget_limit_usd" {
  description = "월 예산(USD). 50%·100%에서 알림. 알림일 뿐 리소스를 멈추지 않는다"
  type        = number
  default     = 20
}
