FROM node:24-alpine AS build
WORKDIR /web
COPY package*.json ./
RUN --mount=type=cache,id=matharena-npm,target=/root/.npm npm ci --no-audit --no-fund
COPY . .
RUN npm test && npm run build

FROM nginx:1.28-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /web/dist /usr/share/nginx/html
