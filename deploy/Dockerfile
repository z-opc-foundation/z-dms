FROM docker.m.daocloud.io/library/eclipse-temurin:17-jre
ENV TZ=Asia/Shanghai LANG=C.UTF-8 LC_ALL=C.UTF-8
COPY z-dms-admin.jar /app/app.jar
EXPOSE 18098
ENTRYPOINT ["sh","-c","exec java $JAVA_OPTS -jar /app/app.jar"]
