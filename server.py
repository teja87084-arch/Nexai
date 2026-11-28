
from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
import json
import urllib.request
import urllib.error
import os

HOST = "0.0.0.0"
PORT = int(os.environ.get("PORT", "3000"))

GEMMA_API = os.environ.get(
    "GEMMA_API",
    "http://127.0.0.1:8080/v1/chat/completions"
)


class NEXAIHandler(SimpleHTTPRequestHandler):

    def log_message(self, format, *args):
        print("[NEXAI]", format % args)

    def cors_headers(self):
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "POST, OPTIONS")
        self.send_header(
            "Access-Control-Allow-Headers",
            "Content-Type, Authorization"
        )

    def do_OPTIONS(self):
        self.send_response(204)
        self.cors_headers()
        self.send_header("Access-Control-Max-Age", "86400")
        self.end_headers()

    def send_json(self, status, data):
        try:
            response = json.dumps(data).encode("utf-8")

            self.send_response(status)
            self.send_header(
                "Content-Type",
                "application/json; charset=utf-8"
            )
            self.send_header("Content-Length", str(len(response)))
            self.cors_headers()
            self.end_headers()

            self.wfile.write(response)
            self.wfile.flush()

        except (BrokenPipeError, ConnectionResetError):
            print("[NEXAI] Client disconnected.")

    def do_POST(self):

        if self.path != "/api/chat":
            self.send_json(404, {"error": "Endpoint not found"})
            return

        try:
            length = int(self.headers.get("Content-Length", 0))

            if length <= 0 or length > 5 * 1024 * 1024:
                self.send_json(400, {"error": "Invalid request size"})
                return

            body = self.rfile.read(length)
            data = json.loads(body.decode("utf-8"))

            messages = data.get("messages", [])

            if not isinstance(messages, list) or not messages:
                self.send_json(400, {"error": "Messages are required"})
                return

            payload = {
                "model": "gemma",
                "messages": messages,
                "stream": True,
                "temperature": 0.7
            }

            request_data = json.dumps(payload).encode("utf-8")

            headers = {
                "Content-Type": "application/json"
            }

            if os.environ.get("GEMMA_API_KEY"):
                headers["Authorization"] = (
                    "Bearer " + os.environ["GEMMA_API_KEY"]
                )

            req = urllib.request.Request(
                GEMMA_API,
                data=request_data,
                headers=headers,
                method="POST"
            )

            print("[NEXAI] Sending request to Gemma...")

            with urllib.request.urlopen(req, timeout=300) as response:

                self.send_response(200)
                self.send_header(
                    "Content-Type",
                    "text/event-stream; charset=utf-8"
                )
                self.send_header("Cache-Control", "no-cache")
                self.cors_headers()
                self.send_header("X-Accel-Buffering", "no")
                self.end_headers()

                print("[NEXAI] Streaming Gemma response...")

                while True:
                    line = response.readline()

                    if not line:
                        break

                    self.wfile.write(line)
                    self.wfile.flush()

                print("[NEXAI] Streaming completed.")

        except urllib.error.HTTPError as e:
            error = e.read().decode("utf-8", errors="replace")
            print("[NEXAI] Gemma HTTP error:", e.code, error)
            self.send_json(
                502,
                {"error": "Gemma API error", "details": error}
            )

        except urllib.error.URLError as e:
            print("[NEXAI] Gemma connection failed:", e)
            self.send_json(
                503,
                {"error": "Cannot connect to Gemma server"}
            )

        except TimeoutError:
            print("[NEXAI] Gemma request timed out.")
            self.send_json(
                504,
                {"error": "Gemma request timed out"}
            )

        except (BrokenPipeError, ConnectionResetError):
            print("[NEXAI] Client disconnected.")

        except Exception as e:
            print("[NEXAI] Error:", repr(e))
            self.send_json(500, {"error": str(e)})


if __name__ == "__main__":

    server = ThreadingHTTPServer((HOST, PORT), NEXAIHandler)
    server.daemon_threads = True

    print(f"NEXAI server running on port {PORT}")
    print("Gemma API:", GEMMA_API)

    try:
        server.serve_forever()

    except KeyboardInterrupt:
        print("\n[NEXAI] Server stopped.")
        server.server_close()

