# Compile Workbench, Workflow and Email together; Cases is a separate image.
#
# Two images: the default is the EKS shell, because the UAT pipeline runs a plain `docker build` in this folder. Local
# Compose and local-build/build.ps1 ask for `--target local`.
FROM node:26.13.0-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
# Optional non-secret redirect override; ordinary builds retain their .env value.
ARG WORKBENCH_ENTRA_REDIRECT_URI
RUN if [ -n "$WORKBENCH_ENTRA_REDIRECT_URI" ]; then export VITE_ENTRA_REDIRECT_URI="$WORKBENCH_ENTRA_REDIRECT_URI"; fi; npm run build

# Local development: nginx on 5173, with the API and modules at their Compose names.
FROM nginx:1.30.7-alpine AS local
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 5173

# EKS: runs as any non-root UID on a read-only root filesystem, on 8080 (deployment/chart). At startup the entrypoint
# renders the template with BACKEND_URL and PUBLIC_URL into /etc/nginx/conf.d, which must be writable, as must /tmp.
# Sign-in needs no build settings: the shell asks the gateway (/api/auth/config), which uses shared-entra.
FROM nginx:1.30.7-alpine AS eks
COPY nginx.non-root.conf /etc/nginx/nginx.conf
COPY nginx.eks.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist /usr/share/nginx/html
ENV BACKEND_URL=http://workbench-api:4000
USER 101
EXPOSE 8080
