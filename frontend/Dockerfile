# Stage 1: Build React SPA with Vite
FROM node:22-alpine AS build
WORKDIR /workspace

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
ARG VITE_API_BASE_URL=""
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}
RUN npm run build

# Stage 2: Nginx reverse proxy & static SPA runtime
FROM nginx:1.27-alpine AS runtime

COPY nginx/nginx.conf /etc/nginx/nginx.conf
COPY nginx/snippets/ /etc/nginx/snippets/
COPY nginx/templates/ /etc/nginx/hirelens-templates/
COPY nginx/40-select-tls-config.sh /docker-entrypoint.d/40-select-tls-config.sh
COPY --from=build /workspace/dist /usr/share/nginx/html

RUN chmod +x /docker-entrypoint.d/40-select-tls-config.sh \
    && rm -f /etc/nginx/conf.d/default.conf

EXPOSE 80 443

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
  CMD wget -qO- http://127.0.0.1/nginx-health >/dev/null || exit 1
