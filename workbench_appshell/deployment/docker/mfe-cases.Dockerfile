# Deployment image of the Cases module: its prebuilt bundle served by the unprivileged nginx on 8080, so it runs as
# any UID. Local development keeps mfe-cases/Dockerfile.
#
# Cases compiles against the frontend's dependencies and shared Flowable source, so its "build" command in
# deployment/dev-deploy.json runs `npm run build:cases` and `npm run check:cases` in frontend/ (via
# deployment/docker/build-dist.sh, outside Docker), writing mfe-cases/dist before `docker build`.
# Build context: the repo root; mfe-cases.Dockerfile.dockerignore lets in only the bundle and the nginx config.
FROM nginx:1.30.7-alpine
COPY deployment/docker/non-root-nginx.conf /etc/nginx/nginx.conf
COPY deployment/docker/mfe-nginx.conf /etc/nginx/conf.d/default.conf
COPY mfe-cases/dist/ /usr/share/nginx/html/
USER 101
EXPOSE 8080
