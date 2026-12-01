#!/usr/bin/env bash

FX=~/Library/javafx-sdk/21.0.2/lib
TEAMS=~/CS460-teams
REPO="$(cd "$(dirname "$0")" && pwd)"
BUILD="$TEAMS/build"
MODS=(--module-path "$FX" --add-modules javafx.controls,javafx.fxml,javafx.media)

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
java "${MODS[@]}" -cp "$BUILD/cc" ControlCenter localhost 6000 &
java "${MODS[@]}" -cp "$BUILD/motion:$TEAMS/ElevatorMotion/resources" Main --bus=localhost:6000 &
java "${MODS[@]}" -cp "$BUILD/screen:$TEAMS/Elevator_System_CMD/command-center/src/main/resources" commandcenter.Main --connect 127.0.0.1 6000 &

wait
