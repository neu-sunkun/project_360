# Multi-stage: build the hashed bundle + manifest, then serve it from a
# minimal nginx image with the cache headers the manifest/integrity
# scheme relies on. `vite preview` (used in earlier local-dev iterations
# of this Dockerfile) is dev tooling and doesn't set these - fine for
# docker-compose, not for a real deployment.
FROM node:26.13.0-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginx:1.30.7-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 5174
