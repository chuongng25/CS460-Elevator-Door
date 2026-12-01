# Control Center. Start the T03 bus first (SBMain 6000), then:
#   make cctest     run the Manager tests (no bus, no JavaFX needed)
#   make drive STEPS="up:5 wait:30"   press buttons on a running bus (see src/Drive.java)
#   make control    run the Control Center (needs every object to compile)
# It reuses the message format from ../src/DoorBus.java and Team 3's classes in ../software-bus/src.
JAVA_HOME ?= $(firstword $(wildcard \
    /opt/homebrew/opt/openjdk*/libexec/openjdk.jdk/Contents/Home \
    /usr/local/opt/openjdk*/libexec/openjdk.jdk/Contents/Home \
    /Library/Java/JavaVirtualMachines/*/Contents/Home \
))

JAVAC = $(if $(JAVA_HOME),$(JAVA_HOME)/bin/javac,javac)
JAVA  = $(if $(JAVA_HOME),$(JAVA_HOME)/bin/java,java)
OUT   = out
BUS_SRC = ../software-bus/src
MODULES = javafx.controls,javafx.fxml,javafx.media
JAVA_FLAGS = -XX:+IgnoreUnrecognizedVMOptions --enable-native-access=ALL-UNNAMED,javafx.graphics --sun-misc-unsafe-memory-access=allow

JAVAFX_LIB ?= $(firstword $(wildcard \
    $(JAVAFX_HOME)/lib \
    $(HOME)/Library/javafx-sdk/*/lib \
    $(HOME)/Downloads/javafx-sdk-*/lib \
    /opt/homebrew/opt/openjfx/lib \
    /usr/local/opt/openjfx/lib \
    /usr/share/openjfx/lib \
))

.PHONY: compile compile-manager control cctest drive clean

# Everything in src/ (needs JavaFX for the elevator panel and Team 3's classes from software-bus)
compile:
	@mkdir -p $(OUT)
	@$(JAVAC) -d $(OUT) --module-path "$(JAVAFX_LIB)" --add-modules $(MODULES) -sourcepath $(BUS_SRC) src/*.java ../src/DoorBus.java

# Only the Manager and its test, so an unfinished object cannot break them
compile-manager:
	@mkdir -p $(OUT)
	@$(JAVAC) -d $(OUT) src/CCManager.java src/CCTest.java

control: compile
	@$(JAVA) $(JAVA_FLAGS) --module-path "$(JAVAFX_LIB)" --add-modules $(MODULES) -cp $(OUT):resources ControlCenter

cctest: compile-manager
	@$(JAVA) -cp $(OUT) CCTest

# presses buttons on a running bus, e.g.  make drive STEPS="up:5 wait:30"  (PORT=6000 by default)
drive: compile
	@$(JAVA) -cp $(OUT) Drive $(or $(PORT),6000) $(STEPS)

clean:
	@python3 -c "import shutil; shutil.rmtree('$(OUT)', ignore_errors=True)"
