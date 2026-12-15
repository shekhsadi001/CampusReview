FROM tomcat:9.0-jdk17
COPY webapp/* /usr/local/tomcat/webapps/ROOT/
EXPOSE 8080FROM tomcat:10.1-jdk17

# sqlite3 command-line tool (the app talks to the database through it)
RUN apt-get update \
 && apt-get install -y --no-install-recommends sqlite3 \
 && rm -rf /var/lib/apt/lists/*

# frontend + web.xml: keep the folder structure (css/, js/, api/, WEB-INF/)
COPY webapp/ /usr/local/tomcat/webapps/ROOT/

# compile the Java backend into WEB-INF/classes
COPY src/ /build/src/
RUN mkdir -p /usr/local/tomcat/webapps/ROOT/WEB-INF/classes \
 && javac -encoding UTF-8 --release 17 \
      -cp "/usr/local/tomcat/lib/servlet-api.jar:/usr/local/tomcat/lib/jsp-api.jar" \
      -d /usr/local/tomcat/webapps/ROOT/WEB-INF/classes \
      /build/src/com/campusreview/*.java

# database schema + folders used at run time
COPY database/ /app/database/
RUN mkdir -p /app/data/outbox

ENV CAMPUS_HOME=/app
ENV CAMPUS_COOKIE_SECURE=true

EXPOSE 8080