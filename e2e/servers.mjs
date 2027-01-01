// A proxy on this computer that answers for automatio.ai.
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import http from "node:http";
import https from "node:https";
import net from "node:net";
import path from "node:path";

const ANSWER = `## What they share

| Gene | Role |
|---|---|
| BRCA1 | [Example entry](https://example.com/brca1) |
| RAD51 | Example entry |

[This](javascript:alert(1)) is text. ![chart](http://127.0.0.1:9/chart.png)
<img src="http://127.0.0.1:9/x.png">`;

/** One row for each name under the instruction, with a value for all but the last. */
const table = (goal) => {
  const names = goal.split("\n\n").pop().split("\n");
  const rows = names.map((name, i) =>
    i === names.length - 1 ? `| ${name} | | |` : `| ${name} | ${1990 + i} | [article](https://example.com/${i}) |`,
  );
  return `Here it is.\n\n| Node | Value | Source |\n|---|---|---|\n${rows.join("\n")}\n`;
};

export const startProxy = (port, dir) => {
  const key = path.join(dir, "key.pem");
  const cert = path.join(dir, "cert.pem");
  execFileSync("openssl", [
    ..."req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=automatio.ai -addext subjectAltName=DNS:automatio.ai -keyout".split(" "),
    key,
    "-out",
    cert,
  ], { stdio: "ignore" });

  const state = { mode: "answer", calls: [], jobs: new Map(), answers: new Map() };
  const api = https.createServer(
    { key: fs.readFileSync(key), cert: fs.readFileSync(cert) },
    (request, response) => {
      let body = "";
      request.on("data", (part) => (body += part));
      request.on("end", () => {
        state.calls.push({
          method: request.method,
          url: request.url,
          key: request.headers.authorization,
          cookie: request.headers.cookie,
          body: body === "" ? undefined : JSON.parse(body),
        });
        const reply = (status, answer) => {
          response.writeHead(status, { "Content-Type": "application/json", "Set-Cookie": "a=b" });
          response.end(JSON.stringify(answer));
        };
        if (/^\d+$/.test(state.mode)) return reply(Number(state.mode), { error: "Refused" });
        if (request.method === "POST") {
          const { idempotencyKey, goal } = JSON.parse(body);
          if (!state.jobs.has(idempotencyKey)) {
            const jobId = `job-${state.jobs.size + 1}`;
            state.jobs.set(idempotencyKey, jobId);
            state.answers.set(jobId, goal.includes("one Markdown table") ? table(goal) : ANSWER);
          }
          return reply(202, { jobId: state.jobs.get(idempotencyKey), status: "running" });
        }
        const jobId = request.url.split("/").pop();
        if (state.mode === "hold") return reply(200, { jobId, status: "running" });
        return reply(200, { jobId, status: "completed", result: state.answers.get(jobId), creditsSpent: 14 });
      });
    },
  );

  http
    .createServer((request, response) => {
      // For the test itself: sets the mode, or tells what arrived.
      if (request.url.startsWith("/mode/")) {
        state.mode = request.url.slice(6);
        return response.end();
      }
      if (request.url === "/state") {
        return response.end(JSON.stringify(state.calls));
      }
      response.writeHead(502).end();
    })
    .on("connect", (request, socket, head) => {
      if (request.url !== "automatio.ai:443") {
        return socket.end("HTTP/1.1 502 No\r\n\r\n");
      }
      const upstream = net.connect(api.address().port, "127.0.0.1", () => {
        socket.write("HTTP/1.1 200 OK\r\n\r\n");
        upstream.write(head);
        socket.pipe(upstream).pipe(socket);
      });
      upstream.on("error", () => socket.destroy());
      socket.on("error", () => upstream.destroy());
    })
    .listen(port, "127.0.0.1");
  api.listen(0, "127.0.0.1");
  return cert;
};
