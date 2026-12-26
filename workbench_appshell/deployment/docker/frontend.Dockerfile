# Deployment image of the shell: the prebuilt production bundle served by nginx, which also proxies /api to the
# backend so the browser reaches the API on the shell's own origin. frontend/Dockerfile builds the same image from
# source for the UAT pipeline, and the local development image.
#
# The bundle is built before `docker build`, by the image's "build" command in deployment/dev-deploy.json
# (deployment/docker/build-dist.sh: npm ci and npm run build on the pinned Node toolchain, outside Docker). That
# command sets the VITE_* settings, which are compiled into the bundle; frontend/.env files never reach the build.
# Build context: the repo root; frontend.Dockerfile.dockerignore lets in only the bundle and the nginx files.
#
# The entrypoint renders the template with BACKEND_URL into /etc/nginx/conf.d.
# With a read-only root filesystem, that directory and /tmp must be writable.
FROM nginx:1.30.7-alpine
COPY frontend/nginx.non-root.conf /etc/nginx/nginx.conf
COPY frontend/nginx.eks.conf.template /etc/nginx/templates/default.conf.template
COPY frontend/dist/ /usr/share/nginx/html/
ENV BACKEND_URL=http://backend:4000
USER 101
EXPOSE 8080
