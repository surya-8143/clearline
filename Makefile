COMPOSE = docker compose --env-file .local/compose/.env -f deploy/compose.yml
.PHONY: up demo chaos down
up:
	python3 scripts/compose-env.py
	mvn -B -ntp -Dmaven.repo.local="$(CURDIR)/.local/m2" package
	$(COMPOSE) up -d --build
demo:
	bash demo.sh
chaos:
	python3 scripts/compose-chaos.py
	python3 scripts/compose-audit.py
down:
	$(COMPOSE) down
