ARG BASE=eclipse-temurin:21-jdk
FROM ${BASE}
WORKDIR /opt/game
COPY .cache/server-release.jar server.jar
COPY server/src/ src/
RUN echo "faeaf247a8b622de940181a96cb21cb20692d3c3da4e8ac3f79cb4af5059aa6c  server.jar" | sha256sum -c - \
    && javac -encoding UTF-8 -cp server.jar -d classes src/mindustry/server/*.java \
    && jar xf server.jar maps/serpulo/fungalPass.msav \
    && mkdir /game && chown 10001:10001 /game
WORKDIR /game
USER 10001:10001
EXPOSE 6567/tcp 6567/udp
ENTRYPOINT ["sh","-ec","mkdir -p config/maps && cp /opt/game/maps/serpulo/fungalPass.msav config/maps/ && exec java -Duser.home=/game -Xms64m -Xmx512m -XX:ActiveProcessorCount=2 -cp /opt/game/classes:/opt/game/server.jar mindustry.server.RewindServer"]
