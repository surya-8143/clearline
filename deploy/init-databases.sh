#!/bin/sh
set -eu
for db in bank_alpha bank_beta switch_db recon_db notifier_db; do
  case "$db" in
    bank_alpha) password=$ALPHA_PASSWORD;; bank_beta) password=$BETA_PASSWORD;;
    switch_db) password=$SWITCH_PASSWORD;; recon_db) password=$RECON_PASSWORD;;
    notifier_db) password=$NOTIFIER_PASSWORD;;
  esac
  psql -v ON_ERROR_STOP=1 --username postgres --dbname postgres -v db="$db" -v role="${db}_app" -v pw="$password" <<'SQL'
CREATE ROLE :"role" LOGIN PASSWORD :'pw';
CREATE DATABASE :"db" OWNER :"role";
REVOKE CONNECT ON DATABASE :"db" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db" TO :"role";
SQL
done
