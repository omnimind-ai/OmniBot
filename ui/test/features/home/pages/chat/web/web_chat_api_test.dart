import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:ui/features/home/pages/chat/web/web_chat_api.dart';

void main() {
  test(
    'same-origin API drops the launch token and requests the active run',
    () async {
      final api = WebChatApi(
        origin: Uri.parse('http://phone:8899/webchat/?token=private'),
        client: MockClient((request) async {
          expect(request.url.origin, 'http://phone:8899');
          expect(request.url.path, '/webchat/api/conversations/1/messages');
          expect(request.url.queryParameters, {
            'mode': 'chat_only',
            'withRun': 'true',
          });
          expect(request.headers.containsKey('Authorization'), isFalse);
          return http.Response.bytes(
            utf8.encode('{"messages":[],"activeRun":{"taskId":"测试"}}'),
            200,
          );
        }),
      );
      addTearDown(api.close);
      expect(api.url('/events'), 'http://phone:8899/webchat/api/events');
      final result = await api.request(
        '/conversations/1/messages',
        query: {'mode': 'chat_only', 'withRun': true, 'unused': null},
      );
      expect(result['activeRun']['taskId'], '测试');
    },
  );

  test(
    'a lost session returns to login without replaying the prompt',
    () async {
      var calls = 0;
      var expired = 0;
      final api = WebChatApi(
        origin: Uri.parse('http://phone:8899/webchat/'),
        client: MockClient((request) async {
          calls++;
          expect(request.method, 'POST');
          expect(jsonDecode(utf8.decode(request.bodyBytes)), {
            'userMessage': '你好',
          });
          return http.Response('{"error":"expired"}', 401);
        }),
      )..onUnauthorized = () => expired++;
      addTearDown(api.close);
      await expectLater(
        api.request(
          '/conversations/7/runs',
          method: 'POST',
          body: {'userMessage': '你好'},
        ),
        throwsA(isA<WebChatFailure>().having((e) => e.status, 'status', 401)),
      );
      expect(calls, 1);
      expect(expired, 1);
    },
  );
}
