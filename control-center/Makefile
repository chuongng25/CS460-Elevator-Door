# Control Center. Start the T03 bus first (SBMain 6000), then:
#   make control    run the Control Center
#   make cctest     run the Control Center tests over the bus
#   make sim        fake buttons (type hall/cabin/fire commands)
# It reuses the message format from ../src/DoorBus.java, so there is only one copy.
JAVA_HOME ?= $(firstword $(wildcard \
    /opt/homebrew/opt/openjdk*/libexec/openjdk.jdk/Contents/Home \
    /usr/local/opt/openjdk*/libexec/openjdk.jdk/Contents/Home \
    /Library/Java/JavaVirtualMachines/*/Contents/Home \
))

JAVAC = $(if $(JAVA_HOME),$(JAVA_HOME)/bin/javac,javac)
JAVA  = $(if $(JAVA_HOME),$(JAVA_HOME)/bin/java,java)
OUT   = out

.PHONY: compile control cctest sim clean

compile:
	@mkdir -p $(OUT)
	@$(JAVAC) -d $(OUT) src/*.java ../src/DoorBus.java

control: compile
	@$(JAVA) -cp $(OUT) ControlCenter

cctest: compile
	@$(JAVA) -cp $(OUT) CCTest

sim: compile
	@$(JAVA) -cp $(OUT) ButtonSim

clean:
	@python3 -c "import shutil; shutil.rmtree('$(OUT)', ignore_errors=True)"
