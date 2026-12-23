"""A disposable test light. Logs actions and controls no hardware."""
import argparse
from http.server import BaseHTTPRequestHandler, HTTPServer
from ipaddress import IPv4Address, IPv4Network

parser = argparse.ArgumentParser()
parser.add_argument("address", type=IPv4Address, help="Your laptop's private Wi-Fi IPv4 address")
args = parser.parse_args()
if not any(args.address in IPv4Network(net) for net in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16")):
    parser.error("Use a private IPv4 address")


class Light(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path not in ("/lamp/on", "/lamp/off"):
            return self.send_error(404)
        print("Demo lamp", self.path.split("/")[-1].upper(), flush=True)
        self.send_response(204)
        self.end_headers()


with HTTPServer((str(args.address), 9020), Light) as server:
    for mode in ("on", "off"):
        print(f"http://{args.address}:9020/lamp/{mode}", flush=True)
    print("Press Ctrl+C to stop.")
    server.serve_forever()
