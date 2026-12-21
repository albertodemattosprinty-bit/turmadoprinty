import { createReadStream, createWriteStream } from "node:fs";
import { mkdtemp, rm, stat } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { spawn } from "node:child_process";
import { pipeline } from "node:stream/promises";
import ffmpegPath from "ffmpeg-static";
import sharp from "sharp";
import { GetObjectCommand, PutObjectCommand } from "@aws-sdk/client-s3";

async function runFfmpeg(args) {
  await new Promise((resolve, reject) => {
    const child = spawn(ffmpegPath, args, { windowsHide: true, stdio: ["ignore", "ignore", "pipe"] });
    let errorText = "";
    child.stderr.setEncoding("utf8");
    child.stderr.on("data", chunk => { errorText = (errorText + chunk).slice(-5000); });
    child.on("error", reject);
    child.on("close", code => code === 0 ? resolve() : reject(new Error(`A compressão de vídeo falhou (FFmpeg ${code}). ${errorText}`)));
  });
}

export async function optimizeCloudCamObject({ client, bucket, key, contentType }) {
  const source = await client.send(new GetObjectCommand({ Bucket: bucket, Key: key }));
  if (!source.Body) throw new Error("O arquivo enviado não foi encontrado no R2.");

  if (contentType.startsWith("image/")) {
    const chunks = [];
    for await (const chunk of source.Body) chunks.push(Buffer.from(chunk));
    const optimized = await sharp(Buffer.concat(chunks), { limitInputPixels: 40_000_000 })
      .rotate()
      .jpeg({ quality: 88, mozjpeg: true, chromaSubsampling: "4:2:0" })
      .toBuffer();
    await client.send(new PutObjectCommand({ Bucket: bucket, Key: key, Body: optimized, ContentLength: optimized.length, ContentType: "image/jpeg", Metadata: { optimized: "true" } }));
    return { size: optimized.length, contentType: "image/jpeg" };
  }

  const workDirectory = await mkdtemp(path.join(os.tmpdir(), "cloudcam-"));
  const inputPath = path.join(workDirectory, "input.mp4");
  const outputPath = path.join(workDirectory, "output.mp4");
  try {
    await pipeline(source.Body, createWriteStream(inputPath));
    await runFfmpeg([
      "-hide_banner", "-loglevel", "error", "-y", "-i", inputPath,
      "-map", "0:v:0", "-map", "0:a?", "-map_metadata", "0",
      "-c:v", "libx264", "-preset", "medium", "-crf", "21", "-pix_fmt", "yuv420p",
      "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", outputPath
    ]);
    const outputInfo = await stat(outputPath);
    await client.send(new PutObjectCommand({ Bucket: bucket, Key: key, Body: createReadStream(outputPath), ContentLength: outputInfo.size, ContentType: "video/mp4", Metadata: { optimized: "true" } }));
    return { size: outputInfo.size, contentType: "video/mp4" };
  } finally {
    await rm(workDirectory, { recursive: true, force: true });
  }
}
