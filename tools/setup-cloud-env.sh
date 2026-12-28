#!/usr/bin/env bash
set -euo pipefail

HOME_DIR="${HOME:-/home/antigravity}"

echo "=== MythicAssets Cloud Environment Setup ==="

# 1. Strip non-interactive early-return guard from ~/.bashrc
if [ -f "$HOME_DIR/.bashrc" ]; then
  sed -i '/case \$- in/,/esac/d' "$HOME_DIR/.bashrc" 2>/dev/null || true
fi

# 2. Install JDK 25 if missing
if ! dpkg -s openjdk-25-jdk >/dev/null 2>&1; then
  echo "[APT] Installing openjdk-25-jdk..."
  sudo apt-get update -qq
  sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq openjdk-25-jdk
else
  echo "[APT] openjdk-25-jdk already installed."
fi

# 3. Persist JAVA_HOME and PATH idempotently
touch "$HOME_DIR/.bashrc"
EXPORTS=(
  'export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64'
  'export PATH="$JAVA_HOME/bin:$PATH"'
)
for line in "${EXPORTS[@]}"; do
  grep -qxF "$line" "$HOME_DIR/.bashrc" || echo "$line" >> "$HOME_DIR/.bashrc"
done

# 4. Configure Gradle Google Maven Central mirror (idempotent)
GRADLE_MIRROR="$HOME_DIR/.gradle/init.d/maven-central-mirror.gradle"
if [ ! -f "$GRADLE_MIRROR" ]; then
  mkdir -p "$(dirname "$GRADLE_MIRROR")"
  cat > "$GRADLE_MIRROR" <<'GRADLE'
gradle.beforeProject { proj ->
    proj.repositories.configureEach { repo ->
        if (repo instanceof org.gradle.api.artifacts.repositories.MavenArtifactRepository) {
            def urlStr = repo.url?.toString()
            if (urlStr != null && (urlStr.startsWith("https://repo.maven.apache.org/maven2") || urlStr.startsWith("https://repo1.maven.org/maven2"))) {
                repo.url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            }
        }
    }
}
GRADLE
fi

echo "=== MythicAssets Environment Ready ==="
