FROM node:22-alpine

# Install ffmpeg for zero-transcode H.264 RTSP/HLS -> YouTube RTMP streaming
RUN apk add --no-cache ffmpeg tzdata

WORKDIR /app
COPY package.json package-lock.json* ./
RUN npm install --omit=dev

COPY src ./src
COPY public ./public

ENV PORT=8787
ENV HOST=0.0.0.0
ENV DATA_DIR=/data

VOLUME ["/data"]
EXPOSE 8787

CMD ["node", "src/index.js"]
