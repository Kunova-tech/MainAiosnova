#!/usr/bin/env bash
# Run once on Amazon Linux 2023: sudo bash deploy/setup-backend.sh
set -euo pipefail
test "$(id -u)" -eq 0 || { echo 'Run this script with sudo.' >&2; exit 1; }
source /etc/os-release
test "$ID" = amzn && test "$VERSION_ID" = 2023 || {
  echo 'This setup script requires Amazon Linux 2023.' >&2; exit 1;
}
script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
# Fail before installing if the selected port belongs to another service.
if ss -H -ltn 'sport = :8082' | grep -q .; then
  if ! systemctl is-active --quiet mainaios-backend.service; then
    echo 'Port 8082 is already in use. Choose another port in the deployment files first.' >&2
    exit 1
  fi
fi
dnf install -y java-21-amazon-corretto-headless
java21="$(rpm -ql java-21-amazon-corretto-headless | grep '/bin/java$' | head -n 1)"
test -x "$java21"
"$java21" -version

id -u maindeploy > /dev/null 2>&1 || useradd --create-home --shell /bin/bash maindeploy
id -u mainbackend > /dev/null 2>&1 || useradd --system --no-create-home --shell /sbin/nologin mainbackend
install -d -o maindeploy -g maindeploy -m 755 /opt/mainaios-backend
install -d -o maindeploy -g maindeploy -m 755 /opt/mainaios-backend/releases
install -d -o maindeploy -g maindeploy -m 700 /home/maindeploy/backend-uploads
install -d -o root -g root -m 755 /etc/mainaios
if [ ! -f /etc/mainaios/backend.env ]; then
  install -o root -g root -m 600 "$script_dir/backend.env.example" /etc/mainaios/backend.env
fi

unit_tmp="$(mktemp)"
sudo_tmp="$(mktemp)"
trap 'rm -f "$unit_tmp" "$sudo_tmp"' EXIT
sed "s|/usr/lib/jvm/java-21-amazon-corretto/bin/java|$java21|" \
  "$script_dir/mainaios-backend.service" > "$unit_tmp"
install -o root -g root -m 644 "$unit_tmp" /etc/systemd/system/mainaios-backend.service
systemd-analyze verify /etc/systemd/system/mainaios-backend.service

printf '%s\n' 'maindeploy ALL=(root) NOPASSWD: /usr/bin/systemctl restart mainaios-backend.service' > "$sudo_tmp"
visudo -cf "$sudo_tmp"
install -o root -g root -m 440 "$sudo_tmp" /etc/sudoers.d/mainaios-backend
systemctl daemon-reload
systemctl enable mainaios-backend.service
echo 'Backend prepared. Enable GitHub variable BACKEND_DEPLOY_ENABLED=true and deploy the first JAR.'
echo 'The service starts on the first deployment; no JAR is installed by setup.'
