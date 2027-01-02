import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../../core_ui.dart';

/// Displays an iOS-style floating top notification banner (works natively on iOS Simulator
/// and free-signed physical iPhones without paid APNs certificates), accompanied by
/// haptic feedback and system alert sound.
class IosPushNotificationBanner {
  static OverlayEntry? _activeEntry;
  static Timer? _dismissTimer;

  static void show(
    BuildContext context, {
    required String title,
    required String body,
    String type = 'INFO',
    VoidCallback? onTap,
  }) {
    final overlay = Overlay.maybeOf(context, rootOverlay: true);
    if (overlay == null) return;

    dismiss();
    HapticFeedback.heavyImpact();
    SystemSound.play(SystemSoundType.alert);

    final entry = OverlayEntry(
      builder: (ctx) => _BannerOverlayWidget(
        title: title,
        body: body,
        type: type,
        onDismiss: dismiss,
        onTap: () {
          dismiss();
          onTap?.call();
        },
      ),
    );

    _activeEntry = entry;
    overlay.insert(entry);
    _dismissTimer = Timer(const Duration(seconds: 5), dismiss);
  }

  static void dismiss() {
    _dismissTimer?.cancel();
    _dismissTimer = null;
    _activeEntry?.remove();
    _activeEntry = null;
  }
}

class _BannerOverlayWidget extends StatefulWidget {
  final String title;
  final String body;
  final String type;
  final VoidCallback onDismiss;
  final VoidCallback onTap;

  const _BannerOverlayWidget({
    required this.title,
    required this.body,
    required this.type,
    required this.onDismiss,
    required this.onTap,
  });

  @override
  State<_BannerOverlayWidget> createState() => _BannerOverlayWidgetState();
}

class _BannerOverlayWidgetState extends State<_BannerOverlayWidget>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller;
  late final Animation<Offset> _slide;

  @override
  void initState() {
    super.initState();
    _controller = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 280),
    );
    _slide = Tween<Offset>(begin: const Offset(0, -1.2), end: Offset.zero).animate(
      CurvedAnimation(parent: _controller, curve: Curves.easeOutCubic),
    );
    _controller.forward();
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Color _accentFor(String t) {
    final upper = t.toUpperCase();
    if (upper.contains('FRAUD') || upper.contains('CANCEL') || upper.contains('REJECT')) {
      return GreenColors.errorRed;
    }
    if (upper.contains('DISPUTE_RESOLVED')) {
      return GreenColors.primaryEmerald;
    }
    if (upper.contains('DISPUTE') ||
        upper.contains('DISPATCH') ||
        upper.contains('ARRIVED') ||
        upper.contains('WITHDRAWAL')) {
      return GreenColors.accentGold;
    }
    return GreenColors.primaryEmerald;
  }

  IconData _iconFor(String t) {
    final upper = t.toUpperCase();
    if (upper.contains('FRAUD')) return Icons.shield_outlined;
    if (upper.contains('DISPUTE')) return Icons.gavel_rounded;
    if (upper.contains('CARBON') || upper.contains('COMPLETED')) return Icons.eco_rounded;
    if (upper.contains('DISPATCH')) return Icons.electric_bolt_rounded;
    if (upper.contains('ARRIVED') || upper.contains('MATCHED')) return Icons.directions_car_filled_rounded;
    if (upper.contains('CANCEL') || upper.contains('NO_DRIVER')) return Icons.cancel_rounded;
    if (upper.contains('KYC')) return Icons.verified_user_rounded;
    if (upper.contains('WITHDRAWAL')) return Icons.account_balance_wallet_rounded;
    return Icons.notifications_active_rounded;
  }

  @override
  Widget build(BuildContext context) {
    final accent = _accentFor(widget.type);
    return Positioned(
      top: 0,
      left: 0,
      right: 0,
      child: SafeArea(
        bottom: false,
        child: SlideTransition(
          position: _slide,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
            child: Dismissible(
              key: ValueKey('${widget.title}-${widget.body}'),
              direction: DismissDirection.up,
              onDismissed: (_) => widget.onDismiss(),
              child: Material(
                color: Colors.transparent,
                child: GestureDetector(
                  onTap: widget.onTap,
                  child: Container(
                    padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
                    decoration: BoxDecoration(
                      color: const Color(0xF5111827),
                      borderRadius: BorderRadius.circular(18),
                      border: Border.all(color: accent.withValues(alpha: 0.55), width: 1.2),
                      boxShadow: [
                        BoxShadow(
                          color: Colors.black.withValues(alpha: 0.45),
                          blurRadius: 18,
                          offset: const Offset(0, 8),
                        ),
                      ],
                    ),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Container(
                          width: 38,
                          height: 38,
                          decoration: BoxDecoration(
                            color: accent.withValues(alpha: 0.16),
                            borderRadius: BorderRadius.circular(12),
                            border: Border.all(color: accent.withValues(alpha: 0.4)),
                          ),
                          child: Icon(_iconFor(widget.type), color: accent, size: 20),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Row(
                                children: [
                                  const Text(
                                    'GREEN MOBILITY',
                                    style: TextStyle(
                                      color: GreenColors.textSecondary,
                                      fontSize: 10,
                                      fontWeight: FontWeight.w700,
                                      letterSpacing: 0.6,
                                    ),
                                  ),
                                  const Spacer(),
                                  Text(
                                    'vừa xong',
                                    style: TextStyle(
                                      color: accent.withValues(alpha: 0.9),
                                      fontSize: 10,
                                      fontWeight: FontWeight.w600,
                                    ),
                                  ),
                                ],
                              ),
                              const SizedBox(height: 3),
                              Text(
                                widget.title,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: const TextStyle(
                                  color: Colors.white,
                                  fontSize: 13.5,
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                              if (widget.body.isNotEmpty) ...[
                                const SizedBox(height: 2),
                                Text(
                                  widget.body,
                                  maxLines: 2,
                                  overflow: TextOverflow.ellipsis,
                                  style: const TextStyle(
                                    color: Colors.white70,
                                    fontSize: 12,
                                    height: 1.35,
                                  ),
                                ),
                              ],
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Reusable Bell icon button with red unread counter badge for AppBars.
class NotificationBellButton extends StatelessWidget {
  final int unreadCount;
  final VoidCallback onPressed;

  const NotificationBellButton({
    super.key,
    required this.unreadCount,
    required this.onPressed,
  });

  @override
  Widget build(BuildContext context) {
    return Stack(
      clipBehavior: Clip.none,
      children: [
        IconButton(
          icon: Icon(
            unreadCount > 0 ? Icons.notifications_active_rounded : Icons.notifications_outlined,
            color: unreadCount > 0 ? GreenColors.primaryEmerald : Colors.white70,
            size: 22,
          ),
          tooltip: 'Thông báo',
          onPressed: onPressed,
        ),
        if (unreadCount > 0)
          Positioned(
            right: 6,
            top: 6,
            child: IgnorePointer(
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 5, vertical: 1),
                constraints: const BoxConstraints(minWidth: 17, minHeight: 17),
                decoration: BoxDecoration(
                  color: GreenColors.errorRed,
                  borderRadius: BorderRadius.circular(10),
                  border: Border.all(color: GreenColors.backgroundDark, width: 1.5),
                ),
                child: Text(
                  unreadCount > 99 ? '99+' : '$unreadCount',
                  textAlign: TextAlign.center,
                  style: const TextStyle(
                    color: Colors.white,
                    fontSize: 9.5,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }
}

class NotificationTileData {
  final String id;
  final String type;
  final String title;
  final String body;
  final bool read;
  final DateTime? createdAt;

  const NotificationTileData({
    required this.id,
    required this.type,
    required this.title,
    required this.body,
    required this.read,
    this.createdAt,
  });
}

class NotificationInboxSheet {
  static Future<void> show(
    BuildContext context, {
    required List<NotificationTileData> items,
    required Future<void> Function() onMarkAllRead,
    required Future<void> Function(String id) onMarkRead,
  }) async {
    await showModalBottomSheet(
      context: context,
      isScrollControlled: true,
      backgroundColor: GreenColors.surfaceDark,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      builder: (ctx) {
        return DraggableScrollableSheet(
          initialChildSize: 0.65,
          minChildSize: 0.4,
          maxChildSize: 0.9,
          expand: false,
          builder: (sheetCtx, scrollController) {
            return StatefulBuilder(
              builder: (stCtx, setSheetState) {
                final hasUnread = items.any((e) => !e.read);
                return Column(
                  children: [
                    const SizedBox(height: 10),
                    Container(
                      width: 40,
                      height: 4,
                      decoration: BoxDecoration(
                        color: Colors.white24,
                        borderRadius: BorderRadius.circular(2),
                      ),
                    ),
                    Padding(
                      padding: const EdgeInsets.fromLTRB(20, 14, 14, 12),
                      child: Row(
                        children: [
                          const Icon(Icons.notifications_rounded, color: GreenColors.primaryEmerald, size: 22),
                          const SizedBox(width: 8),
                          const Expanded(
                            child: Text(
                              'Hộp thư Thông báo',
                              style: TextStyle(
                                color: Colors.white,
                                fontSize: 17,
                                fontWeight: FontWeight.bold,
                              ),
                            ),
                          ),
                          if (hasUnread)
                            TextButton(
                              onPressed: () async {
                                await onMarkAllRead();
                                if (sheetCtx.mounted) Navigator.of(sheetCtx).pop();
                              },
                              child: const Text(
                                'Đọc tất cả',
                                style: TextStyle(
                                  color: GreenColors.primaryEmerald,
                                  fontWeight: FontWeight.w700,
                                  fontSize: 12.5,
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                    const Divider(height: 1, color: GreenColors.cardBorder),
                    Expanded(
                      child: items.isEmpty
                          ? const Center(
                              child: Text(
                                'Chưa có thông báo nào.',
                                style: TextStyle(color: GreenColors.textSecondary, fontSize: 13),
                              ),
                            )
                          : ListView.separated(
                              controller: scrollController,
                              padding: const EdgeInsets.all(14),
                              itemCount: items.length,
                              separatorBuilder: (_, __) => const SizedBox(height: 10),
                              itemBuilder: (_, idx) {
                                final n = items[idx];
                                final dt = n.createdAt?.toLocal();
                                final timeStr = dt != null
                                    ? '${dt.hour.toString().padLeft(2, '0')}:${dt.minute.toString().padLeft(2, '0')} • ${dt.day}/${dt.month}'
                                    : '';
                                return InkWell(
                                  onTap: () async {
                                    if (!n.read) {
                                      await onMarkRead(n.id);
                                    }
                                    if (sheetCtx.mounted) Navigator.of(sheetCtx).pop();
                                  },
                                  borderRadius: BorderRadius.circular(14),
                                  child: Container(
                                    padding: const EdgeInsets.all(14),
                                    decoration: BoxDecoration(
                                      color: n.read
                                          ? GreenColors.cardDark
                                          : GreenColors.primaryEmerald.withValues(alpha: 0.1),
                                      borderRadius: BorderRadius.circular(14),
                                      border: Border.all(
                                        color: n.read
                                            ? GreenColors.cardBorder
                                            : GreenColors.primaryEmerald.withValues(alpha: 0.4),
                                      ),
                                    ),
                                    child: Column(
                                      crossAxisAlignment: CrossAxisAlignment.start,
                                      children: [
                                        Row(
                                          children: [
                                            Expanded(
                                              child: Text(
                                                n.title,
                                                style: TextStyle(
                                                  color: Colors.white,
                                                  fontSize: 13.5,
                                                  fontWeight: n.read ? FontWeight.w600 : FontWeight.w800,
                                                ),
                                              ),
                                            ),
                                            if (!n.read)
                                              Container(
                                                width: 8,
                                                height: 8,
                                                decoration: const BoxDecoration(
                                                  color: GreenColors.primaryEmerald,
                                                  shape: BoxShape.circle,
                                                ),
                                              ),
                                          ],
                                        ),
                                        const SizedBox(height: 4),
                                        Text(
                                          n.body,
                                          style: const TextStyle(
                                            color: Colors.white70,
                                            fontSize: 12.5,
                                            height: 1.4,
                                          ),
                                        ),
                                        if (timeStr.isNotEmpty) ...[
                                          const SizedBox(height: 6),
                                          Text(
                                            timeStr,
                                            style: const TextStyle(
                                              color: GreenColors.textSecondary,
                                              fontSize: 11,
                                            ),
                                          ),
                                        ],
                                      ],
                                    ),
                                  ),
                                );
                              },
                            ),
                    ),
                  ],
                );
              },
            );
          },
        );
      },
    );
  }
}
