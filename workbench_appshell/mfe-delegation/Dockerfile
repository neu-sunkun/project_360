FROM node:26.13.0-alpine AS build
WORKDIR /app/mfe-delegation
COPY mfe-delegation/package*.json ./
RUN npm ci
COPY mfe-delegation/ ./
COPY frontend/flowable-shared-components/src/platform/live.ts frontend/flowable-shared-components/src/platform/runtime.ts /app/frontend/flowable-shared-components/src/platform/
RUN npm run build
FROM nginx:1.30.7-alpine
COPY deployment/docker/non-root-nginx.conf /etc/nginx/nginx.conf
COPY mfe-delegation/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/mfe-delegation/dist /usr/share/nginx/html
USER 101:101
EXPOSE 8080
