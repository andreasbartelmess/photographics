#!/bin/sh
# Startbefehl im Flatpak: Java 25 liegt unter /app/jre
export JAVA_HOME=/app/jre
# Anwendungs-ID = Flatpak-ID (Testfassung: ….Devel, darf nur ihren eigenen D-Bus-Namen belegen)
export PG_APP_ID="${FLATPAK_ID:-de.andreasbartelmess.Photographics}"
exec /app/share/photographics/bin/photographics "$@"
