# syntax=docker/dockerfile:1
# Build from the repository root: the web server configuration lives in infrastructure/.
FROM node:26-alpine AS build
WORKDIR /build
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-fund --no-audit
COPY frontend/ ./
# Compressing once here spares nginx from doing it for every request.
RUN npm run build && find dist -type f \( -name '*.js' -o -name '*.css' -o -name '*.svg' -o -name '*.html' \) -exec gzip -9 -k {} +

FROM nginx:1.31-alpine
COPY infrastructure/nginx/nginx.conf infrastructure/nginx/proxy.conf infrastructure/nginx/trusted-proxies.conf /etc/nginx/
COPY --from=build /build/dist /usr/share/nginx/html
USER nginx
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO /dev/null http://127.0.0.1:8080/healthz || exit 1
ENTRYPOINT ["nginx", "-g", "daemon off;"]
