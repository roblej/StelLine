"""Read an exact Naver Cafe article through the dedicated m8 Chromium profile."""

import hmac
import itertools
import json
import os
import re
import time
from contextlib import closing
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import urlsplit
from urllib.request import Request, urlopen

import websocket


CDP = "http://127.0.0.1:19222"
NAVER = "https://apis.naver.com"
TOKEN = os.environ["CAFE_ARTICLE_BROWSER_TOKEN"]
ALLOWED_CAFES = {int(value) for value in os.environ["CAFE_ARTICLE_BROWSER_CAFE_IDS"].split(",")}
ARTICLE_PATH = re.compile(r"/articles/([1-9][0-9]{0,11})/([1-9][0-9]{0,11})")
SESSION_EXPIRED_ERROR_CODES = {"0004"}


class NaverSessionExpiredError(Exception):
    pass


def browser_request(path, method="GET"):
    with urlopen(Request(CDP + path, method=method), timeout=3) as response:
        return response.read()


def read_article(cafe_id, article_id):
    path = f"/cafe-web/cafe-articleapi/v2.1/cafes/{cafe_id}/articles/{article_id}"
    url = NAVER + path + "?query=&boardType=L&useCafeId=true&requestFrom=A"
    tab = json.loads(browser_request("/json/new?about:blank", "PUT"))
    try:
        with closing(websocket.create_connection(
            tab["webSocketDebuggerUrl"], timeout=3, suppress_origin=True
        )) as conn:
            ids = itertools.count(1)

            def call(method, params):
                request_id = next(ids)
                conn.send(json.dumps({"id": request_id, "method": method, "params": params}))
                while True:
                    message = json.loads(conn.recv())
                    if message.get("id") == request_id:
                        if "error" in message:
                            raise RuntimeError("Chromium rejected a browser request")
                        return message["result"]

            call("Page.navigate", {"url": url})
            deadline = time.monotonic() + 10
            while time.monotonic() < deadline:
                result = call("Runtime.evaluate", {
                    "expression": """JSON.stringify({
                        url: location.href,
                        text: document.querySelector('pre')?.textContent
                            || document.body?.innerText || ''
                    })""",
                    "returnByValue": True,
                })
                value = result["result"].get("value")
                if value:
                    page = json.loads(value)
                    address = urlsplit(page["url"])
                    if address.hostname == "nid.naver.com":
                        raise NaverSessionExpiredError("Naver login session expired")
                    if address.scheme == "https" and address.hostname == "apis.naver.com" and address.path == path:
                        try:
                            data = json.loads(page["text"])
                        except json.JSONDecodeError:
                            time.sleep(0.2)
                            continue
                        result = data.get("result") or {}
                        error_code = str(result.get("errorCode") or "").strip()
                        if error_code in SESSION_EXPIRED_ERROR_CODES:
                            raise NaverSessionExpiredError(
                                f"Naver login session expired (errorCode={error_code})"
                            )
                        article = result.get("article")
                        if article and article.get("contentHtml"):
                            return {"result": {"article": {
                                key: article.get(key) for key in ("subject", "contentHtml", "writer")
                            }}}
                        return None
                time.sleep(0.2)
            return None
    finally:
        browser_request("/json/close/" + tab["id"])


class ArticleHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        if not hmac.compare_digest(self.headers.get("Authorization", ""), "Bearer " + TOKEN):
            self.send_error(HTTPStatus.UNAUTHORIZED)
            return
        match = ARTICLE_PATH.fullmatch(self.path)
        if not match or int(match[1]) not in ALLOWED_CAFES:
            self.send_error(HTTPStatus.NOT_FOUND)
            return
        try:
            article = read_article(int(match[1]), int(match[2]))
        except NaverSessionExpiredError:
            self.log_error(
                "Naver login session expired while reading cafe=%s article=%s",
                match[1],
                match[2],
            )
            body = json.dumps({
                "code": "NAVER_SESSION_EXPIRED",
                "message": "Naver login session expired in the signed-in Chromium profile",
            }).encode()
            self.send_response(HTTPStatus.SERVICE_UNAVAILABLE)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        except (OSError, RuntimeError, ValueError, KeyError, websocket.WebSocketException):
            self.send_error(HTTPStatus.BAD_GATEWAY, "Browser unavailable")
            return
        if article is None:
            self.send_error(HTTPStatus.NOT_FOUND, "Article body unavailable in the signed-in profile")
            return
        body = json.dumps(article, ensure_ascii=False).encode()
        self.send_response(HTTPStatus.OK)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__ == "__main__":
    if not TOKEN:
        raise SystemExit("Reader authentication token is required")
    HTTPServer((os.environ["CAFE_ARTICLE_BROWSER_BIND"], 18782), ArticleHandler).serve_forever()
