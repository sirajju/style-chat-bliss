#!/usr/bin/env bash
# Installs the GitHub Actions runner for Bliss deploys on 192.168.1.230 and turns automatic deploys on.
# Run from Git Bash on the laptop:  bash scripts/install-runner.sh
set -euo pipefail
repo=sirajju/style-chat-bliss
host=${BLISS_HOST:-sirajju@192.168.1.230}
ssh=/c/Windows/System32/OpenSSH/ssh.exe
ver=$(gh api repos/actions/runner/releases/latest -q .tag_name | sed 's/^v//')
token=$(gh api -X POST repos/$repo/actions/runners/registration-token -q .token)
printf '%s\n' "$token" | "$ssh" "$host" "set -e; read -r TOKEN
mkdir -p ~/actions-runner && cd ~/actions-runner
curl -sfL -o runner.tgz https://github.com/actions/runner/releases/download/v$ver/actions-runner-linux-x64-$ver.tar.gz
tar xzf runner.tgz && rm runner.tgz
./config.sh --unattended --replace --url https://github.com/$repo --token \"\$TOKEN\" --name bliss-230 --labels bliss-server --work _work
mkdir -p ~/.config/systemd/user
printf '[Unit]\nDescription=GitHub Actions runner for Bliss deploys\nAfter=network-online.target\n\n[Service]\nWorkingDirectory=%%h/actions-runner\nExecStart=%%h/actions-runner/run.sh\nRestart=always\nRestartSec=10\n\n[Install]\nWantedBy=default.target\n' > ~/.config/systemd/user/bliss-runner.service
systemctl --user daemon-reload && systemctl --user enable --now bliss-runner
sleep 8; systemctl --user is-active bliss-runner"
gh variable set BLISS_DEPLOY --repo $repo --body on
gh api repos/$repo/actions/runners -q '.runners[] | "runner \(.name): \(.status)"'
echo "Automatic deploys are on."
