FROM python:3.11-alpine
# Refugio Relay — sin dependencias de terceros (solo stdlib Python)
WORKDIR /srv
COPY refugio_relay ./refugio_relay
RUN adduser -D -u 10001 refugio && mkdir -p /data && chown -R refugio /data
USER refugio
VOLUME /data
EXPOSE 5222
# Sin registros de contenido; datos en /data
CMD ["python", "-m", "refugio_relay", "--listen", "0.0.0.0:5222", "--data", "/data"]
