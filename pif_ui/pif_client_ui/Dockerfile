FROM nginx:1.29.8-alpine@sha256:5616878291a2eed594aee8db4dade5878cf7edcb475e59193904b198d9b830de
COPY nginx/nginx.conf /etc/nginx/nginx.conf.template
COPY nginx/start.sh /opt/start.sh
COPY dist/ /opt/app-root/src/
USER 101:101
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=5s --retries=3 CMD wget -q -O /dev/null http://127.0.0.1:8080/healthz || exit 1
STOPSIGNAL SIGQUIT
ENTRYPOINT ["/bin/sh", "/opt/start.sh"]
