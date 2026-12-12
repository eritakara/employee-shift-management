FROM tomcat:10.1-jdk21-temurin AS build

WORKDIR /app

COPY dokoTsubu-master/src ./src

RUN apt-get update && apt-get install -y curl \
    && mkdir -p src/main/webapp/WEB-INF/lib \
    && curl -f -sSLo src/main/webapp/WEB-INF/lib/postgresql-42.7.12.jar https://repo1.maven.org/maven2/org/postgresql/postgresql/42.7.12/postgresql-42.7.12.jar \
    && curl -f -sSLo src/main/webapp/WEB-INF/lib/HikariCP-5.1.0.jar https://repo1.maven.org/maven2/com/zaxxer/HikariCP/5.1.0/HikariCP-5.1.0.jar \
    && curl -f -sSLo src/main/webapp/WEB-INF/lib/slf4j-api-2.0.12.jar https://repo1.maven.org/maven2/org/slf4j/slf4j-api/2.0.12/slf4j-api-2.0.12.jar \
    && printf '%s  %s\n' \
      31fbf6f06b2217fb51d5100cee51b22625cc81640da0679b47914e54c1e6377c src/main/webapp/WEB-INF/lib/postgresql-42.7.12.jar \
      a47a6ee62379694ee52c30036f0931b72f9aee2a801d590341ed82bd839e2134 src/main/webapp/WEB-INF/lib/HikariCP-5.1.0.jar \
      a79502b8abdfbd722846a27691226a4088682d6d35654f9b80e2a9ccacf7ed47 src/main/webapp/WEB-INF/lib/slf4j-api-2.0.12.jar \
      | sha256sum -c - \
    && apt-get purge -y curl && apt-get autoremove -y && rm -rf /var/lib/apt/lists/* \
    && mkdir -p build/classes target/shiftflow \
    && find src/main/java -name "*.java" > sources.txt \
    && javac --release 21 -encoding UTF-8 \
      -cp "$CATALINA_HOME/lib/servlet-api.jar:src/main/webapp/WEB-INF/lib/*" \
      -d build/classes @sources.txt \
    && if [ -d src/main/resources ]; then cp -r src/main/resources/. build/classes/; fi \
    && cp -r src/main/webapp/. target/shiftflow/ \
    && mkdir -p target/shiftflow/WEB-INF/classes \
    && cp -r build/classes/. target/shiftflow/WEB-INF/classes/ \
    && jar --create --file target/ROOT.war -C target/shiftflow .

FROM tomcat:10.1-jre21-temurin

ENV PORT=10000
ENV SHIFTFLOW_DATA_DIR=/opt/shiftflow/data

RUN rm -rf "$CATALINA_HOME/webapps/"* \
    && mkdir -p /opt/shiftflow/data \
    && groupadd --system shiftflow \
    && useradd --system --gid shiftflow --home-dir /opt/shiftflow --shell /usr/sbin/nologin shiftflow \
    && chown -R shiftflow:shiftflow /opt/shiftflow "$CATALINA_HOME/conf" "$CATALINA_HOME/logs" "$CATALINA_HOME/temp" "$CATALINA_HOME/work" "$CATALINA_HOME/webapps"

COPY --from=build --chown=shiftflow:shiftflow /app/target/ROOT.war "$CATALINA_HOME/webapps/ROOT.war"

# root ではなく専用ユーザーで実行する (CMD で server.xml を書き換えるため conf の所有権も付与済み)
USER shiftflow

EXPOSE 10000

# Render無料プランなどのコンテナ実行環境に適合させるため、以下のコンフィグ調整を行ってからTomcatを起動します:
# 1. 待ち受けポートを Render がデフォルトでヘルスチェックする 10000番ポート (${PORT}) に変更。
# 2. 不要なシャットダウンポート (8005) を完全に無効化 (-1) して、ヘルスチェック接続時における誤動作やポート衝突を防止。
CMD ["sh", "-c", "mkdir -p \"${SHIFTFLOW_DATA_DIR:-/opt/shiftflow/data}\" && sed -i \"s/port=\\\"8080\\\" protocol=\\\"HTTP\\/1.1\\\"/port=\\\"${PORT:-10000}\\\" protocol=\\\"HTTP\\/1.1\\\"/\" \"$CATALINA_HOME/conf/server.xml\" && sed -i \"s/port=\\\"8005\\\" shutdown=\\\"SHUTDOWN\\\"/port=\\\"-1\\\" shutdown=\\\"SHUTDOWN\\\"/\" \"$CATALINA_HOME/conf/server.xml\" && sed -i \"s#<Engine name=\\\"Catalina\\\" defaultHost=\\\"localhost\\\">#<Engine name=\\\"Catalina\\\" defaultHost=\\\"localhost\\\"><Valve className=\\\"org.apache.catalina.valves.RemoteIpValve\\\" remoteIpHeader=\\\"x-forwarded-for\\\" protocolHeader=\\\"x-forwarded-proto\\\" />#\" \"$CATALINA_HOME/conf/server.xml\" && exec catalina.sh run"]
