#!/usr/bin/env bash
# Starts the whole demo on one bus: bus, our Door (car 1) and DoorFleet (cars 2-4), our Control Center,
# Team 4's cars and Team 5's panel. Ctrl+C stops everything.
#
# Where things are is worked out for you. Override any of these if needed:
#   JAVA_HOME  a JDK 21 or newer (default: the newest one the Mac has)
#   FX         the JavaFX lib folder (default: the newest ~/Library/javafx-sdk/*/lib)
#   TEAMS      the folder that holds CS460_T03_ElevatorProject, ElevatorMotion and Elevator_System_CMD
#              (default: ~/CS460-teams if it exists, else the folder next to this repo)
#   BUILD      where the compiled classes go (default: a temp folder)
# Team 5's repo (Elevator_System_CMD) must be on the branch final-evelvator-system.
set -e

REPO="$(cd "$(dirname "$0")" && pwd)"

if [ -z "$JAVA_HOME" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME="$(/usr/libexec/java_home -v 21+ 2>/dev/null || true)"
fi
if [ -n "$JAVA_HOME" ]; then
  export JAVA_HOME
  export PATH="$JAVA_HOME/bin:$PATH"
fi

FX="${FX:-$(ls -d "$HOME"/Library/javafx-sdk/*/lib 2>/dev/null | sort | tail -1)}"
if [ -z "$FX" ] || [ ! -d "$FX" ]; then
  echo "JavaFX lib folder not found. Set FX=/path/to/javafx-sdk/lib" >&2
  exit 1
fi

if [ -z "$TEAMS" ]; then
  if [ -d "$HOME/CS460-teams" ]; then TEAMS="$HOME/CS460-teams"; else TEAMS="$(dirname "$REPO")"; fi
fi
for d in CS460_T03_ElevatorProject ElevatorMotion Elevator_System_CMD; do
  if [ ! -d "$TEAMS/$d" ]; then
    echo "Missing $TEAMS/$d. Set TEAMS=/folder/that/holds/it" >&2
    exit 1
  fi
done

BUILD="${BUILD:-${TMPDIR:-/tmp}/cs460-build}"
MODS=(--module-path "$FX" --add-modules javafx.controls,javafx.fxml,javafx.media)

echo "Java: $(javac -version 2>&1)   JavaFX: $FX   Teams: $TEAMS   Build: $BUILD"

javac -nowarn -d "$BUILD/bus"    $(find "$TEAMS/CS460_T03_ElevatorProject/src" -name '*.java')
javac -nowarn -d "$BUILD/door"   "${MODS[@]}" "$REPO"/src/*.java
javac -nowarn -d "$BUILD/cc"     "${MODS[@]}" -sourcepath "$REPO/software-bus/src" "$REPO"/control-center/src/*.java "$REPO/src/DoorBus.java"
javac -nowarn -d "$BUILD/motion" "${MODS[@]}" $(find "$TEAMS/ElevatorMotion/src" -name '*.java')
javac -nowarn -d "$BUILD/screen" "${MODS[@]}" $(find "$TEAMS/Elevator_System_CMD/command-center/src/main/java" -name '*.java')

trap 'kill 0' EXIT

java -cp "$BUILD/bus" SoftwareBus.SBMain 6000 &
until nc -z localhost 6000; do sleep 0.5; done

java "${MODS[@]}" -cp "$BUILD/door" DoorGUI &
java -cp "$BUILD/door" DoorFleet localhost 6000 &
java "${MODS[@]}" -cp "$BUILD/cc:$REPO/control-center/resources" ControlCenter localhost 6000 &
java "${MODS[@]}" -cp "$BUILD/motion:$TEAMS/ElevatorMotion/resources" Main --bus=localhost:6000 &
java "${MODS[@]}" -cp "$BUILD/screen:$TEAMS/Elevator_System_CMD/command-center/src/main/resources" commandcenter.Main --connect 127.0.0.1 6000 &

wait
