# Deployment image of one federated module (MFE), chosen by the MFE build argument (its directory, e.g.
# mfe-client360): the module's prebuilt bundle served by the unprivileged nginx on 8080, so it runs as any UID. The
# EKS chart only copies these files into the shell's pod. Local development keeps <mfe>/Dockerfile.
#
# The bundle is built before `docker build`, by the image's "build" command in deployment/dev-deploy.json
# (deployment/docker/build-dist.sh: npm ci and npm run build on the pinned Node toolchain, outside Docker).
# Build context: the repo root; mfe.Dockerfile.dockerignore lets in only the modules' dist folders and the nginx config.
FROM nginx:1.30.7-alpine
ARG MFE
COPY deployment/docker/non-root-nginx.conf /etc/nginx/nginx.conf
COPY deployment/docker/mfe-nginx.conf /etc/nginx/conf.d/default.conf
COPY ${MFE}/dist/ /usr/share/nginx/html/
USER 101
EXPOSE 8080
