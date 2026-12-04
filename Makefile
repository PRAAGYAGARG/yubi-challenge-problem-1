IMAGE ?= yubi-bond-engine:1.0.0
MAVEN_IMAGE ?= maven:3.9.9-eclipse-temurin-21@sha256:3a4ab3276a087bf276f79cae96b1af04f53731bec53fb2e651aca79e4b10211e
M2_DIR ?= $(if $(HOME),$(HOME),$(USERPROFILE))/.m2

.PHONY: run test test-integration stack-up stack-down run-stack bench mutation check clean

run:
	mkdir -p "$(CURDIR)/out"
	chmod 777 "$(CURDIR)/out"
	docker build -t $(IMAGE) .
	docker run --rm -v "$(CURDIR)/out:/app/out" $(IMAGE)

test:
	docker run --rm -v "$(CURDIR)":/w -v "$(M2_DIR)":/root/.m2 -w /w $(MAVEN_IMAGE) mvn -B -ntp verify

test-integration:
	mvn -B -ntp -Pintegration verify

stack-up:
	docker compose up -d --build

stack-down:
	docker compose down -v

run-stack:
	"$(MAKE)" stack-up
	bash scripts/verify-stack.sh ; status=$$?; "$(MAKE)" stack-down; exit $$status

bench:
	mkdir -p "$(CURDIR)/out"
	chmod 777 "$(CURDIR)/out"
	docker run --rm -v "$(CURDIR)/out:/app/out" $(IMAGE) --bond.eval.mode=bench

mutation:
	mvn -B -ntp org.pitest:pitest-maven:mutationCoverage

check:
	bash scripts/check-structure.sh && bash scripts/check-words.sh

clean:
	rm -rf target out
