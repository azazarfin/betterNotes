FROM node:22-alpine
WORKDIR /app
COPY package.json server.mjs ./
RUN mkdir -p /data && chown -R node:node /app /data
USER node
ENV PORT=8787
ENV HOST=0.0.0.0
ENV DATA_DIR=/data
VOLUME ["/data"]
EXPOSE 8787
CMD ["node", "server.mjs"]
