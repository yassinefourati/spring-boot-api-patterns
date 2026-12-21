.PHONY: help build test itest run stop logs dev clean verify-all \
        infra-up infra-down infra-destroy infra-logs infra-ps \
        monitoring-up monitoring-down monitoring-reload

# PROJECT accepts 1..10 or 01..10
PROJECT ?=
_num        = $(shell printf '%02d' $(PROJECT) 2>/dev/null)
_project_dir = $(shell ls -d $(CURDIR)/$(_num)-* 2>/dev/null | head -1)

define require_project
	@if [ -z "$(PROJECT)" ] || [ -z "$(_project_dir)" ]; then \
		echo "PROJECT must be a number 1-10, e.g. make $@ PROJECT=8"; exit 1; fi
endef

help:
	@echo "Spring API Reference — developer commands"
	@echo ""
	@echo "  make build    [PROJECT=N]   package one project or all (skip tests)"
	@echo "  make test     [PROJECT=N]   unit tests only (no Docker needed)"
	@echo "  make itest    [PROJECT=N]   unit + Testcontainers integration tests (needs Docker)"
	@echo "  make dev       PROJECT=N    start shared infra, then run the app with hot reload"
	@echo "  make run       PROJECT=N    build and start the project's own docker compose"
	@echo "  make stop      PROJECT=N    stop it"
	@echo "  make logs      PROJECT=N    follow the app container log"
	@echo "  make infra-up | infra-down | infra-destroy | infra-logs | infra-ps"
	@echo "  make monitoring-up | monitoring-down | monitoring-reload"
	@echo "  make verify-all             compile every project and report failures"

build:
ifdef PROJECT
	$(require_project)
	cd $(_project_dir) && mvn -B package -DskipTests
else
	mvn -B package -DskipTests
endif

test:
ifdef PROJECT
	$(require_project)
	cd $(_project_dir) && mvn -B test
else
	mvn -B test
endif

itest:
ifdef PROJECT
	$(require_project)
	cd $(_project_dir) && mvn -B verify
else
	mvn -B verify
endif

run:
	$(require_project)
	cd $(_project_dir)/docker && docker compose up --build

stop:
	$(require_project)
	cd $(_project_dir)/docker && docker compose down

logs:
	$(require_project)
	cd $(_project_dir)/docker && docker compose logs -f app

dev: infra-up
	$(require_project)
	cd $(_project_dir) && mvn spring-boot:run

verify-all:
	@failed=""; for d in $(CURDIR)/[01][0-9]-*/; do \
		echo "▶ $$(basename $$d)"; \
		(cd $$d && mvn -B -q test-compile) || failed="$$failed $$(basename $$d)"; \
	done; \
	if [ -n "$$failed" ]; then echo "✗ Failed:$$failed"; exit 1; else echo "✓ All projects compile"; fi

clean:
	mvn -B -q clean

infra-up:
	docker compose -f docker-compose.infra.yml up -d
	@echo "PostgreSQL :5432 · Redis :6379 · Kafka :9092 · Kafka UI http://localhost:8080"
	@echo "RabbitMQ http://localhost:15672 · RustFS http://localhost:9001/rustfs/console/ · Jaeger http://localhost:16686 · pgAdmin http://localhost:5050"

infra-down:
	docker compose -f docker-compose.infra.yml down

infra-destroy:
	docker compose -f docker-compose.infra.yml down -v

infra-logs:
	docker compose -f docker-compose.infra.yml logs -f

infra-ps:
	docker compose -f docker-compose.infra.yml ps

monitoring-up:
	docker compose -f docker-compose.infra.yml -f docker-compose.monitoring.yml up -d
	@echo "Prometheus http://localhost:9090 · Grafana http://localhost:3000 (admin/admin) · Alertmanager http://localhost:9093"

monitoring-down:
	docker compose -f docker-compose.infra.yml -f docker-compose.monitoring.yml stop prometheus grafana alertmanager

monitoring-reload:
	curl -fsS -X POST http://localhost:9090/-/reload && echo "Prometheus config reloaded"
