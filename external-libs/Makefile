#
# Copyright (c) 2026, David Uhden Collado
# Copyright (c) 2022-2026, r4v3r23
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
# http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

LIBANON    = linux-x86_64/libanonero.so
NPROC     ?= $(shell nproc)
CONTAINER ?= docker
# Rootless Podman needs keep-id so the bind-mounted checkout is writable by the
# build.  Docker runs the bind mount as the caller already.
CONTAINER_RUN_FLAGS :=
ifneq (,$(findstring podman,$(notdir $(CONTAINER))))
CONTAINER_RUN_FLAGS += --userns=keep-id
endif
# Pinned to a digest for reproducibility; bump deliberately.
override BASE              := debian@sha256:6ebd97fa83deb272194a2cf015b3d26a4d538e9ad3a7a79d544c8af5b0a01443   # debian:bookworm
# Debian snapshot the toolchain is frozen to (time-stable reproducibility).
override SNAPSHOT          := 20260824T000000Z
# Fixed timestamp for deterministic archive metadata; do not derive it from the wall clock.
override SOURCE_DATE_EPOCH := 1704067200

.PHONY: all android linux clean purge distclean help patches check-monero

all: android linux
android: arm64-v8a armeabi-v7a include/wallet2_api.h VERSION
linux:   linux-x86_64 $(LIBANON) include/wallet2_api.h VERSION

help:
	@echo "targets: android (arm64-v8a armeabi-v7a), linux (linux-x86_64 + libanonero.so)"
	@echo "engine:  $(CONTAINER)    jobs: $(NPROC)"
	@echo "patches: apply the pinned ANONERO wallet-API patches to official Monero"

arm64-v8a:    ; @$(MAKE) --no-print-directory image TARGET=android64 ABI=$@
armeabi-v7a:  ; @$(MAKE) --no-print-directory image TARGET=android32 ABI=$@
linux-x86_64: ; @$(MAKE) --no-print-directory image TARGET=linux     ABI=$@

arm64-v8a armeabi-v7a linux-x86_64: patches build.sh Containerfile openssl-android-api.patch

image: patches
	@command -v $(CONTAINER) >/dev/null || { echo "$(CONTAINER) not found"; exit 1; }
	@echo "==> $(TARGET) -> $(ABI)  ($(CONTAINER), -j$(NPROC))"
	-$(CONTAINER) container rm anonero-$(TARGET) -f >/dev/null 2>&1
	$(CONTAINER) build -f Containerfile --build-arg TARGET=$(TARGET) --build-arg NPROC=$(NPROC) \
	    --build-arg BASE=$(BASE) --build-arg SNAPSHOT=$(SNAPSHOT) \
	    --build-arg SOURCE_DATE_EPOCH=$(SOURCE_DATE_EPOCH) -t anonero-$(TARGET) .
	$(CONTAINER) create -it --name anonero-$(TARGET) anonero-$(TARGET) bash >/dev/null
	rm -rf $(ABI) && mkdir -p $(ABI)
	$(CONTAINER) cp anonero-$(TARGET):/opt/out/. $(ABI)/
	-$(CONTAINER) container rm anonero-$(TARGET) -f >/dev/null
	@# docker runs as root; hand the artifacts back to the invoking user
	-@chown -R $${SUDO_UID:-$$(id -u)}:$${SUDO_GID:-$$(id -g)} $(ABI)

# Built inside the archives' own image, so it links against that glibc -- a host build
# would raise the minimum glibc for everyone running the desktop app.
$(LIBANON): linux-x86_64 include/wallet2_api.h ../app/CMakeLists.txt ../app/src/main/cpp/anonero.cpp ../app/src/main/cpp/anonero.h
	@echo "==> libanonero.so (linux-x86_64)"
	# :Z makes the bind mount usable on SELinux hosts; HOME=/tmp gives CMake a
	# writable cache directory when the container user is the invoking user.
	$(CONTAINER) run --rm $(CONTAINER_RUN_FLAGS) -e HOME=/tmp \
	    -v $(CURDIR)/..:/anonero:Z -w /anonero anonero-linux sh -c \
	    'cmake -S app -B external-libs/linux-x86_64/.build -D ANON_ABI=linux-x86_64 \
	           -D CMAKE_BUILD_TYPE=Release && \
	     cmake --build external-libs/linux-x86_64/.build -j$(NPROC)'
	cp linux-x86_64/.build/libanonero.so $@
	-@chown -R $${SUDO_UID:-$$(id -u)}:$${SUDO_GID:-$$(id -g)} linux-x86_64

include:
	mkdir -p include

include/wallet2_api.h: patches include
	cp monero/src/wallet/api/wallet2_api.h include/wallet2_api.h
	@# ditto
	-@chown -R $${SUDO_UID:-$$(id -u)}:$${SUDO_GID:-$$(id -g)} include

VERSION: patches
	@echo "ANONERO `git -C . rev-parse --short HEAD 2>/dev/null || echo unknown` with monero `git -C monero describe --tags --always 2>/dev/null || echo unknown`" > VERSION
	-@chown $${SUDO_UID:-$$(id -u)}:$${SUDO_GID:-$$(id -g)} VERSION

# Prepare the Monero source tree before it is copied into the container.
# The patch helper also prepares nested dependencies on an already patched tree.
patches: check-monero
	@./patches/apply.sh

check-monero:
	@test -f monero/Makefile || { \
	    echo "monero submodule not initialised -- run: git submodule update --init --recursive" >&2; \
	    exit 1; \
	}

clean:
	-rm -rf arm64-v8a armeabi-v7a linux-x86_64 include VERSION

# Also removes images from the pre-refactor Makefile's naming scheme.
purge: clean
	-for i in anonero-android64 anonero-android32 anonero-linux \
	          monero-android-arm64 monero-android-arm32 \
	          monero-android-x86_64 monero-android-x86; do \
	    $(CONTAINER) container rm $$i -f >/dev/null 2>&1; \
	    $(CONTAINER) image rm $$i -f >/dev/null 2>&1; \
	  done; true

distclean: clean
	-for t in android64 android32 linux; do $(CONTAINER) image rm anonero-$$t -f; done
