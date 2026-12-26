# Build context: repository root. Only Cases and required shared inputs are copied.
FROM node:26.13.0-alpine AS build
WORKDIR /app/frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/tsconfig.json frontend/flowable.styles.mjs ./
COPY frontend/flowable-shared-components ./flowable-shared-components
COPY mfe-cases /app/mfe-cases
RUN npm run build:cases && npm run check:cases
FROM nginx:1.30.7-alpine
COPY mfe-cases/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/mfe-cases/dist /usr/share/nginx/html
EXPOSE 8080
