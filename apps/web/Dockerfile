FROM node:22-alpine AS builder
RUN corepack enable && corepack prepare pnpm@10.28.2 --activate

WORKDIR /repo

# Copy workspace manifests first for layer caching
COPY pnpm-workspace.yaml package.json pnpm-lock.yaml ./
COPY packages/core/package.json ./packages/core/package.json
COPY apps/web/package.json ./apps/web/package.json
COPY apps/portal/package.json ./apps/portal/package.json

RUN pnpm install --frozen-lockfile --filter @yorozuya/core... --filter @yorozuya/web...

# Copy SSOT spec, shared core, and web app
COPY packages/spec ./packages/spec
COPY packages/core ./packages/core
COPY apps/web ./apps/web

ARG VITE_BASE_PATH=/app/
ARG VITE_DEFAULT_PORTAL_URL=
ENV VITE_BASE_PATH=$VITE_BASE_PATH
ENV VITE_DEFAULT_PORTAL_URL=$VITE_DEFAULT_PORTAL_URL

RUN pnpm --filter @yorozuya/web build

FROM nginx:1.27-alpine AS runner
COPY apps/web/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /repo/apps/web/dist /usr/share/nginx/html/app
EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
