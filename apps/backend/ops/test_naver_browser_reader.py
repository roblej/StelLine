import importlib
import json
import os
import sys
import threading
import types
import unittest
from http.server import HTTPServer
from unittest import mock
from urllib.error import HTTPError
from urllib.request import Request, urlopen

try:
    import websocket  # noqa: F401
except ModuleNotFoundError:
    fake_websocket = types.ModuleType("websocket")

    class WebSocketException(Exception):
        pass

    fake_websocket.WebSocketException = WebSocketException
    fake_websocket.create_connection = lambda *args, **kwargs: None
    sys.modules["websocket"] = fake_websocket

TEST_TOKEN = "test-reader-token"
TEST_CAFE_ID = 29424353

os.environ.setdefault("CAFE_ARTICLE_BROWSER_TOKEN", TEST_TOKEN)
os.environ.setdefault("CAFE_ARTICLE_BROWSER_CAFE_IDS", str(TEST_CAFE_ID))


def load_reader():
    os.environ["CAFE_ARTICLE_BROWSER_TOKEN"] = TEST_TOKEN
    os.environ["CAFE_ARTICLE_BROWSER_CAFE_IDS"] = str(TEST_CAFE_ID)
    module = importlib.import_module("naver_browser_reader")
    importlib.reload(module)
    return module


class ReaderTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.reader = load_reader()
        cls.server = HTTPServer(("127.0.0.1", 0), cls.reader.ArticleHandler)
        cls.port = cls.server.server_address[1]
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()
        cls.thread.join(timeout=5)

    def url(self, cafe_id, article_id):
        return f"http://127.0.0.1:{self.port}/articles/{cafe_id}/{article_id}"

    def request(self, url, token=TEST_TOKEN):
        request = Request(url)
        if token is not None:
            request.add_header("Authorization", "Bearer " + token)
        try:
            with urlopen(request, timeout=5) as response:
                return response.status, dict(response.headers), response.read().decode()
        except HTTPError as error:
            body = error.read().decode()
            error.close()
            return error.code, dict(error.headers), body

    def patch_api_response(self, cafe_id, article_id, payload):
        tab = {"id": "tab-api", "webSocketDebuggerUrl": "ws://127.0.0.1:19222/devtools/page/api"}
        url = (
            f"https://apis.naver.com/cafe-web/cafe-articleapi/v2.1/cafes/"
            f"{cafe_id}/articles/{article_id}?query=&boardType=L&useCafeId=true&requestFrom=A"
        )
        page = {"url": url, "text": json.dumps(payload)}
        conn = mock.MagicMock()
        conn.recv.side_effect = [
            json.dumps({"id": 1, "result": {}}),
            json.dumps({"id": 2, "result": {"result": {"value": json.dumps(page)}}}),
        ]

        def fake_browser_request(path, method="GET"):
            if path.startswith("/json/new"):
                return json.dumps(tab).encode()
            return b""

        return (
            mock.patch.object(self.reader, "browser_request", side_effect=fake_browser_request),
            mock.patch.object(self.reader.websocket, "create_connection", return_value=conn),
            conn,
        )

    def test_nid_redirect_raises_session_expired(self):
        tab = {"id": "tab-1", "webSocketDebuggerUrl": "ws://127.0.0.1:19222/devtools/page/1"}
        page = {
            "url": "https://nid.naver.com/nidlogin.login?mode=form",
            "text": "",
        }

        conn = mock.MagicMock()
        conn.recv.side_effect = [
            json.dumps({"id": 1, "result": {}}),
            json.dumps({"id": 2, "result": {"result": {"value": json.dumps(page)}}}),
        ]

        def fake_browser_request(path, method="GET"):
            if path.startswith("/json/new"):
                return json.dumps(tab).encode()
            return b""

        with (
            mock.patch.object(self.reader, "browser_request", side_effect=fake_browser_request),
            mock.patch.object(
                self.reader.websocket, "create_connection", return_value=conn
            ),
        ):
            with self.assertRaises(self.reader.NaverSessionExpiredError):
                self.reader.read_article(TEST_CAFE_ID, 123)
        conn.close.assert_called_once()

    def test_session_expired_returns_503_json(self):
        with mock.patch.object(
            self.reader,
            "read_article",
            side_effect=self.reader.NaverSessionExpiredError("expired"),
        ):
            status, headers, body = self.request(self.url(TEST_CAFE_ID, 123))

        self.assertEqual(status, 503)
        self.assertEqual(headers.get("Content-Type"), "application/json")
        payload = json.loads(body)
        self.assertEqual(payload["code"], "NAVER_SESSION_EXPIRED")
        self.assertIn("message", payload)

    def test_api_not_logged_in_returns_503_json(self):
        payload = {"result": {"errorCode": "0004", "reason": "로그인하지 않았습니다."}}
        browser_patch, ws_patch, conn = self.patch_api_response(TEST_CAFE_ID, 123, payload)
        with browser_patch, ws_patch:
            status, headers, body = self.request(self.url(TEST_CAFE_ID, 123))

        self.assertEqual(status, 503)
        self.assertEqual(headers.get("Content-Type"), "application/json")
        self.assertEqual(json.loads(body)["code"], "NAVER_SESSION_EXPIRED")
        conn.close.assert_called_once()

    def test_api_deleted_article_returns_404(self):
        payload = {
            "result": {
                "errorCode": "4003",
                "reason": "삭제되었거나 존재하지 않는 게시글입니다.",
            }
        }
        browser_patch, ws_patch, conn = self.patch_api_response(TEST_CAFE_ID, 123, payload)
        with browser_patch, ws_patch:
            status, _, _ = self.request(self.url(TEST_CAFE_ID, 123))

        self.assertEqual(status, 404)
        conn.close.assert_called_once()

    def test_missing_article_returns_404(self):
        with mock.patch.object(self.reader, "read_article", return_value=None):
            status, _, _ = self.request(self.url(TEST_CAFE_ID, 123))

        self.assertEqual(status, 404)

    def test_invalid_token_returns_401(self):
        status, _, _ = self.request(self.url(TEST_CAFE_ID, 123), token="wrong")

        self.assertEqual(status, 401)

    def test_normal_article_returns_200_json(self):
        article = {
            "result": {
                "article": {
                    "subject": "제목",
                    "contentHtml": "<p>본문</p>",
                    "writer": {"nick": "작성자"},
                }
            }
        }
        with mock.patch.object(self.reader, "read_article", return_value=article):
            status, headers, body = self.request(self.url(TEST_CAFE_ID, 123))

        self.assertEqual(status, 200)
        self.assertEqual(headers.get("Content-Type"), "application/json")
        self.assertEqual(json.loads(body), article)


if __name__ == "__main__":
    unittest.main()
