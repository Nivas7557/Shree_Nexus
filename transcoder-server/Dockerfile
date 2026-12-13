FROM node:20-slim

# Install FFmpeg for real-time live stream quality transcoding (RAM-only, zero disk writes)
RUN apt-get update && \
    apt-get install -y --no-install-recommends ffmpeg ca-certificates && \
    rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev
COPY server.js ./

# Hugging Face Spaces default port is 7860 (works on Oracle VPS / Docker too)
ENV PORT=7860
EXPOSE 7860

CMD ["node", "server.js"]
