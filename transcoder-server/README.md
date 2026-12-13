# ShreeNexus Live Cloud Transcoder Relay (Experiments)

Real-time FFmpeg streaming transcoder that converts single-file 1080p/4K streams on-the-fly into **1080p, 720p, 540p, 480p, or 360p** in RAM before sending bytes to your phone/TV — saving mobile data without waiting for a full download.

## Free Deploy Option (No Credit Card Required): Hugging Face Private Space
1. Create a free account on [Hugging Face](https://huggingface.co) (no credit/debit card required).
2. Click **New Space** -> select **Docker (Blank)** -> set visibility to **Private**.
3. Upload the 3 files from this folder (`Dockerfile`, `package.json`, `server.js`) directly from your phone browser.
4. Wait ~2 minutes for the Space status to turn **Running**.
5. Generate a free Read Access Token (`hf_...`) in your Hugging Face Settings -> Access Tokens.
6. In **ShreeNexus -> Settings -> 5. Experiments (Beta Labs)**:
   - Turn ON **Enable Custom Quality Cloud Transcoder**.
   - Paste your Space URL (e.g., `https://yourname-shree-transcoder.hf.space`).
   - Paste your `hf_...` token in **Private Access / HF Token**.

## Alternative: Any Docker VPS (Oracle Cloud Always Free / Local PC)
```bash
docker build -t shree-transcoder .
docker run -d -p 7860:7860 -e ACCESS_TOKEN=my_secret_pass shree-transcoder
```
