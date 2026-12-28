# Stages: poms (the POMs alone, for the cache of the libraries), builder (the platform and the core from their submodules, the
# protocol and the server, built into the WAR with the production frontend bundle), extensions-build and extensions (the extensions that
# come with Joi, as JARs) and runtime (the image, the default target, so it must stay the last stage). The node is not part of the image:
# it runs on the user's machines. Build from the repository root, with the submodules checked out (git clone --recurse-submodules, or
# git submodule update --init).

# Only the POMs of the reactor (the root POM, the platform and its protocol, the core and its protocol, the protocol, the server, the extensions, and joi-sherpa and
# joi-node, which the root POM lists but nothing here builds), in their folders: the builder downloads the libraries before it copies
# any source, so that layer is rebuilt only when a POM changes. A COPY can't keep the folders of a wildcard without BuildKit, hence a
# stage of its own; its result is the same files as long as the POMs are the same, so the COPY --from below stays cached.
FROM alpine:3 AS poms

COPY pom.xml /build/pom.xml
COPY llm-vaadin-commons /build/llm-vaadin-commons
COPY llm-vaadin-commons-extensions /build/llm-vaadin-commons-extensions
COPY joi-protocol /build/joi-protocol
COPY joi-sherpa /build/joi-sherpa
COPY joi-core /build/joi-core
COPY joi-server /build/joi-server
COPY joi-node /build/joi-node
COPY joi-extensions /build/joi-extensions
RUN find /build -mindepth 2 -type f ! -name pom.xml -delete \
    && find /build -mindepth 1 -depth -type d -empty -delete

FROM maven:3.9-eclipse-temurin-25 AS builder

# libatomic: the Node.js that Vaadin downloads for the frontend build needs it (from Node 26 on), the Maven image has none
RUN apt-get update && apt-get install -y --no-install-recommends libatomic1 && rm -rf /var/lib/apt/lists/*

WORKDIR /build

# Cache dependencies: everything the root reactor needs (the libraries and Maven plugins of the platform, the protocol, the core, the server and
# the extensions), its own modules left out; joi-sherpa and joi-node are not built here, so their libraries are not fetched. What
# go-offline can't see (what a Maven plugin loads while it runs, Node.js and the npm packages of the frontend) is downloaded by the
# builds below. An empty llm-vaadin-commons or joi-core means the submodules were not checked out.
# Maven Central answers 429 (too many requests) now and then: each Maven run is tried up to three times, a minute and a half apart;
# a later try goes on with what the local repository already has.
COPY --from=poms /build /build
RUN for attempt in 1 2 3; do \
        mvn dependency:go-offline -B -f /build/pom.xml -pl '!joi-sherpa,!joi-node' && break; \
        [ "$attempt" = 3 ] && exit 1; sleep 90; \
    done

# The sources, then the WAR: one run of the root reactor builds the parent POM, the platform's protocol, the platform, the core's protocol,
# the protocol, the core and the server (-am). Tests are skipped; run them outside. install, not just package: the JARs of the platform and the core and the server's classes JAR go
# into the local Maven repository, where the extensions find them (the extensions stage below starts from this stage); the WAR's copy
# there is deleted again. The frontend tooling (node_modules, Node.js in ~/.vaadin, the npm cache) is deleted in the same step, so it
# never gets into a layer.
COPY llm-vaadin-commons/protocol/src ./llm-vaadin-commons/protocol/src
COPY llm-vaadin-commons/src ./llm-vaadin-commons/src
COPY joi-core/protocol/src ./joi-core/protocol/src
COPY joi-protocol/src ./joi-protocol/src
COPY joi-core/src ./joi-core/src
COPY joi-server/src ./joi-server/src
# the commit the build is made from (git.properties, shown by Administration -> Update); the builder stage only, never in the image
COPY .git ./.git
RUN for attempt in 1 2 3; do \
        mvn install -B -DskipTests -Pproduction -f /build/pom.xml -pl joi-server -am && break; \
        [ "$attempt" = 3 ] && exit 1; sleep 90; \
    done \
    && mkdir /war && cp joi-server/target/joi-server-*.war /war/ROOT.war \
    && find "$HOME/.m2/repository/io/github/enerccio/joi-server" -name '*.war' -delete \
    && rm -rf joi-server/node_modules "$HOME/.vaadin" "$HOME/.npm" "$HOME/.cache"

# The extensions that come with Joi (from llm-vaadin-commons-extensions: the model providers Anthropic Claude, Google Gemini and xAI Grok
# and the prompt history; and Joi's own Marginalia's books and LingoLLM's usage), built against the platform the builder installed (Joi's own
# against the core and the server's classes JAR, which install also put there). Not part of the server's image: they are loaded from the extensions folder of the data
# folder, which is a volume (see joi-extensions/docker-compose.yml). BuildKit skips these stages for the runtime image.
FROM builder AS extensions-build

COPY llm-vaadin-commons-extensions/anthropic/src ./llm-vaadin-commons-extensions/anthropic/src
COPY llm-vaadin-commons-extensions/google-genai/src ./llm-vaadin-commons-extensions/google-genai/src
COPY llm-vaadin-commons-extensions/grok/src ./llm-vaadin-commons-extensions/grok/src
COPY llm-vaadin-commons-extensions/prompt-history/src ./llm-vaadin-commons-extensions/prompt-history/src
COPY joi-extensions/marginalia-books/src ./joi-extensions/marginalia-books/src
COPY joi-extensions/lingollm-usage/src ./joi-extensions/lingollm-usage/src
COPY joi-extensions/nomd/src ./joi-extensions/nomd/src
# One Maven run for all of them. The tests are not compiled (nothing uses a test JAR of these). Not in parallel (-T): it saves no time,
# and the AspectJ weaving of a thread per CPU runs out of heap.
RUN mkdir /jars \
    && for attempt in 1 2 3; do \
        mvn package -B -Dmaven.test.skip=true -f /build/pom.xml -pl llm-vaadin-commons-extensions/anthropic,llm-vaadin-commons-extensions/google-genai,llm-vaadin-commons-extensions/grok,llm-vaadin-commons-extensions/prompt-history,joi-extensions/marginalia-books,joi-extensions/lingollm-usage,joi-extensions/nomd && break; \
        [ "$attempt" = 3 ] && exit 1; sleep 90; \
    done \
    && cp llm-vaadin-commons-extensions/anthropic/target/*.jar llm-vaadin-commons-extensions/google-genai/target/*.jar llm-vaadin-commons-extensions/grok/target/*.jar llm-vaadin-commons-extensions/prompt-history/target/*.jar joi-extensions/*/target/*.jar /jars/

# The extension JARs; the command copies them into the mounted folder /output, replacing the ones from an earlier build
# (a bind mount exists only when a container runs, so they can't be copied out during the build)
FROM alpine:3 AS extensions

COPY --from=extensions-build /jars /jars

CMD ["sh", "-c", "mkdir -p /output && rm -f /output/*.jar && cp /jars/*.jar /output/ && ls -l /output"]

FROM jetty:12-jdk25-eclipse-temurin AS runtime

# first, before anything that changes with the source (the WAR): this layer stays cached over normal deploys
USER root
# ffmpeg is optional: the server uses it for the speech of Higgs Audio (flac) and for mp3 of a wav, and works without
# it. Build without it with --build-arg WITH_FFMPEG=false
ARG WITH_FFMPEG=true
RUN if [ "$WITH_FFMPEG" = "true" ]; then \
        apt-get update && apt-get install -y --no-install-recommends ffmpeg && rm -rf /var/lib/apt/lists/*; \
    fi

# Blender, headless, with the "VRM format" add-on: the server converts the user's 3D models and animation clips with it (the
# scripts convert_avatar.py and convert_animation.py run in `blender -b`). The official build is the one from blender.org
# (checked against the sha256 it publishes), version BLENDER_VERSION: use the version the scripts were tried with. It is
# built for x86_64 only: on another architecture (an Apple silicon host) the image is made without it and says so;
# build for x86_64 there with --platform linux/amd64 (emulated, slow). Without it the conversions fail and an upload of
# finished models (.joim) still works. The add-on is installed from extensions.blender.org into the user folder of
# Blender (BLENDER_USER_RESOURCES, the name Blender reads: with any other name it uses the home folder of whoever runs it, and the
# server, which runs as jetty, would not find what root installed), which the jetty user owns; the check runs as jetty, as the server does. Build without Blender (about 1 GB smaller) with
# --build-arg WITH_BLENDER=false
ARG WITH_BLENDER=true
ARG BLENDER_VERSION=5.2.1
ENV BLENDER_USER_RESOURCES=/opt/blender-user
RUN if [ "$WITH_BLENDER" != "true" ]; then \
        echo "Blender is left out (WITH_BLENDER=$WITH_BLENDER)"; \
    elif [ "$(uname -m)" != "x86_64" ]; then \
        echo "WARNING: blender.org builds Blender for Linux on x86_64 only, this image is $(uname -m): it has no Blender"; \
    else \
        set -e; \
        apt-get update && apt-get install -y --no-install-recommends curl ca-certificates xz-utils \
            libx11-6 libxext6 libxi6 libxxf86vm1 libxfixes3 libxrender1 libxkbcommon0 libsm6 libice6 \
            libgl1 libegl1 libwayland-client0 libwayland-cursor0 libwayland-egl1 libdecor-0-0 \
        && rm -rf /var/lib/apt/lists/*; \
        series="${BLENDER_VERSION%.*}"; \
        base="https://download.blender.org/release/Blender${series}"; \
        archive="blender-${BLENDER_VERSION}-linux-x64.tar.xz"; \
        curl -fsSL --retry 5 --retry-all-errors -o "/tmp/${archive}" "${base}/${archive}"; \
        expected="$(curl -fsSL --retry 5 --retry-all-errors "${base}/blender-${BLENDER_VERSION}.sha256" | awk -v f="${archive}" '$2 == f {print $1}')"; \
        test -n "$expected"; \
        echo "${expected}  /tmp/${archive}" | sha256sum -c -; \
        mkdir /opt/blender && tar -xJf "/tmp/${archive}" -C /opt/blender --strip-components=1 && rm "/tmp/${archive}"; \
        ln -s /opt/blender/blender /usr/local/bin/blender; \
        if ldd /opt/blender/blender | grep "not found"; then echo "Blender misses libraries"; exit 1; fi; \
        mkdir -p "$BLENDER_USER_RESOURCES"; \
        blender --online-mode -b --factory-startup --command extension install --sync --enable vrm; \
        chown -R jetty:jetty "$BLENDER_USER_RESOURCES"; \
        setpriv --reuid=jetty --regid=jetty --init-groups blender -b --factory-startup --python-expr "import os, bpy, addon_utils; bpy.ops.wm.read_factory_settings(use_empty=True); m = addon_utils.enable('bl_ext.blender_org.vrm', default_set=True); assert os.path.realpath(bpy.utils.resource_path('USER')).startswith(os.path.realpath(os.environ['BLENDER_USER_RESOURCES'])), bpy.utils.resource_path('USER'); assert m is not None and hasattr(bpy.types.Armature, 'vrm_addon_extension'); print('VRM add-on ok')" | grep "VRM add-on ok"; \
    fi

USER jetty
WORKDIR $JETTY_BASE

RUN java -jar "$JETTY_HOME/start.jar" --create-startd \
    --add-modules=server,http,ee11-deploy,ee11-websocket-jakarta,ee11-webapp,ee11-jsp

COPY --from=builder /war/ROOT.war $JETTY_BASE/webapps/ROOT.war

USER root
RUN mkdir -p /var/joi/data && chown -R jetty:jetty /var/joi
# no COPY --chmod: it needs BuildKit, which the classic builder of older docker/docker-compose v1 lacks
COPY docker-entrypoint.sh /usr/local/bin/joi-entrypoint.sh
COPY joi-server/src/main/jetty/joi-converter.xml /usr/local/etc/joi-converter.xml
RUN chmod 755 /usr/local/bin/joi-entrypoint.sh && chmod 644 /usr/local/etc/joi-converter.xml

# the data folder: the database, the key of the stored secrets, the uploaded files (the compose file mounts it)
ENV JOI_DATA=/var/joi/data

# starts as root to fix the owner of the data folder (a bind mount created by Docker is owned by root), then runs
# Jetty as jetty, see docker-entrypoint.sh
EXPOSE 8080

# healthy when /health answers 200 (the application is up and the database answers); the image has no curl, so bash opens
# the socket. Vaadin takes a while to start, hence the long start period
HEALTHCHECK --interval=30s --timeout=5s --start-period=120s --retries=3 \
    CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080 && printf "GET /health HTTP/1.0\r\nHost: localhost\r\n\r\n" >&3 && head -n1 <&3 | grep -q "HTTP/1\.. 200"' || exit 1

ENTRYPOINT ["/usr/local/bin/joi-entrypoint.sh"]
CMD ["java", "-jar", "/usr/local/jetty/start.jar"]
