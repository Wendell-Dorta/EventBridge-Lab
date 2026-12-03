FROM nginxinc/nginx-unprivileged:1.27-alpine

USER root
RUN apk add --no-cache openssl && \
    mkdir -p /etc/nginx/certs && \
    chown -R 101:101 /etc/nginx/certs

COPY nginx.conf /etc/nginx/nginx.conf
COPY waf.conf /etc/nginx/waf.conf
COPY entrypoint.sh /entrypoint.sh
RUN sed -i 's/\r$//' /entrypoint.sh && chmod +x /entrypoint.sh

USER 101
EXPOSE 8080 8443
ENTRYPOINT ["/entrypoint.sh"]
