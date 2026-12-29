import 'api_client.dart';

class AppNotificationModel {
  final String id;
  final String type;
  final String title;
  final String body;
  final bool read;
  final DateTime? createdAt;

  const AppNotificationModel({
    required this.id,
    required this.type,
    required this.title,
    required this.body,
    required this.read,
    this.createdAt,
  });

  factory AppNotificationModel.fromJson(Map<String, dynamic> json) {
    return AppNotificationModel(
      id: (json['id'] ?? '').toString(),
      type: (json['type'] ?? 'INFO').toString(),
      title: (json['title'] ?? 'Green Mobility').toString(),
      body: (json['body'] ?? '').toString(),
      read: json['read'] == true || json['isRead'] == true,
      createdAt: json['createdAt'] != null
          ? DateTime.tryParse(json['createdAt'].toString())
          : null,
    );
  }

  AppNotificationModel copyWith({bool? read}) {
    return AppNotificationModel(
      id: id,
      type: type,
      title: title,
      body: body,
      read: read ?? this.read,
      createdAt: createdAt,
    );
  }
}

class NotificationFeedResult {
  final List<AppNotificationModel> items;
  final int unreadCount;

  const NotificationFeedResult({
    required this.items,
    required this.unreadCount,
  });
}

class NotificationApi {
  final ApiClient apiClient;

  NotificationApi({required this.apiClient});

  Future<NotificationFeedResult> fetchFeed({int limit = 30}) async {
    final res = await apiClient.dio.get('/notifications', queryParameters: {'limit': limit});
    final data = res.data;
    if (data is Map<String, dynamic> && data['data'] is Map<String, dynamic>) {
      final inner = data['data'] as Map<String, dynamic>;
      final rawItems = inner['items'] as List? ?? [];
      final items = rawItems
          .whereType<Map<String, dynamic>>()
          .map(AppNotificationModel.fromJson)
          .toList();
      final unread = (inner['unreadCount'] as num?)?.toInt() ??
          items.where((i) => !i.read).length;
      return NotificationFeedResult(items: items, unreadCount: unread);
    }
    return const NotificationFeedResult(items: [], unreadCount: 0);
  }

  Future<void> markRead(String notificationId) async {
    await apiClient.dio.patch('/notifications/$notificationId/read');
  }

  Future<void> markAllRead() async {
    await apiClient.dio.patch('/notifications/read-all');
  }

  Future<void> registerDeviceToken({
    required String fcmToken,
    required String platform,
    String? deviceName,
  }) async {
    await apiClient.dio.post('/notifications/device-token', data: {
      'fcmToken': fcmToken,
      'platform': platform,
      if (deviceName != null) 'deviceName': deviceName,
    });
  }
}
