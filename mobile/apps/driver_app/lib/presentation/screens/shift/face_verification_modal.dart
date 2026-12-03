import 'dart:async';
import 'dart:io';
import 'package:camera/camera.dart';
import 'package:core_model/core_model.dart';
import 'package:core_ui/core_ui.dart';
import 'package:flutter/material.dart';
import 'package:flutter_bloc/flutter_bloc.dart';
import 'package:image_picker/image_picker.dart';
import '../../bloc/driver/driver_cubit.dart';

class FaceVerificationModal extends StatefulWidget {
  final String driverName;

  const FaceVerificationModal({super.key, required this.driverName});

  @override
  State<FaceVerificationModal> createState() => _FaceVerificationModalState();
}

class _FaceVerificationModalState extends State<FaceVerificationModal>
    with SingleTickerProviderStateMixin, WidgetsBindingObserver {
  late AnimationController _laserController;
  late Animation<double> _laserAnimation;

  final ImagePicker _picker = ImagePicker();
  CameraController? _cameraController;
  List<CameraDescription> _cameras = [];
  int _selectedCameraIndex = 0;
  bool _isInitializingCamera = true;
  bool _isTakingPicture = false;
  String? _cameraUnavailableReason;

  String? _capturedImagePath;
  bool _isScanning = false;
  FaceVerifyResult? _verificationResult;
  String? _errorMessage;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);

    // 1.5 second laser scanning sweep
    _laserController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 1500),
    )..repeat(reverse: true);

    _laserAnimation = Tween<double>(begin: 0.0, end: 1.0).animate(
      CurvedAnimation(parent: _laserController, curve: Curves.easeInOut),
    );

    _initLiveCamera();
  }

  Future<void> _initLiveCamera({int? cameraIndex}) async {
    if (mounted) {
      setState(() {
        _isInitializingCamera = true;
        _cameraUnavailableReason = null;
      });
    }

    try {
      if (_cameras.isEmpty) {
        _cameras = await availableCameras();
      }

      if (_cameras.isEmpty) {
        if (mounted) {
          setState(() {
            _isInitializingCamera = false;
            _cameraUnavailableReason =
                'Thiết bị không có camera trực tiếp (hoặc đang chạy Simulator). Bạn có thể chọn ảnh từ thư viện để xác thực.';
          });
        }
        return;
      }

      int targetIndex;
      if (cameraIndex != null && cameraIndex >= 0 && cameraIndex < _cameras.length) {
        targetIndex = cameraIndex;
      } else {
        // Prefer front camera for selfie biometrics
        final frontIdx = _cameras.indexWhere((c) => c.lensDirection == CameraLensDirection.front);
        targetIndex = frontIdx != -1 ? frontIdx : 0;
      }
      _selectedCameraIndex = targetIndex;

      final previousController = _cameraController;
      _cameraController = null;
      await previousController?.dispose();

      final controller = CameraController(
        _cameras[targetIndex],
        ResolutionPreset.medium,
        enableAudio: false,
      );

      await controller.initialize();

      if (!mounted) {
        await controller.dispose();
        return;
      }

      setState(() {
        _cameraController = controller;
        _isInitializingCamera = false;
        _cameraUnavailableReason = null;
      });
    } on CameraException catch (e) {
      if (!mounted) return;
      String reason;
      if (e.code == 'CameraAccessDenied' ||
          e.code == 'CameraAccessDeniedWithoutPrompt' ||
          e.code == 'CameraAccessRestricted') {
        reason = 'Quyền truy cập Camera đang bị từ chối. Vui lòng bật trong Cài đặt > Green Driver > Camera.';
      } else {
        reason = 'Không thể khởi tạo Camera trực tiếp (${e.code}). Bạn có thể dùng nút Chụp hệ thống hoặc chọn ảnh từ Thư viện.';
      }
      setState(() {
        _isInitializingCamera = false;
        _cameraUnavailableReason = reason;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _isInitializingCamera = false;
        _cameraUnavailableReason = 'Không thể mở Camera trực tiếp: $e';
      });
    }
  }

  Future<void> _switchCamera() async {
    if (_cameras.length < 2 || _isInitializingCamera || _isScanning || _isTakingPicture) return;
    final nextIndex = (_selectedCameraIndex + 1) % _cameras.length;
    await _initLiveCamera(cameraIndex: nextIndex);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    final controller = _cameraController;
    if (controller == null || !controller.value.isInitialized) return;

    if (state == AppLifecycleState.inactive || state == AppLifecycleState.paused) {
      controller.dispose();
      _cameraController = null;
    } else if (state == AppLifecycleState.resumed && _capturedImagePath == null) {
      _initLiveCamera(cameraIndex: _selectedCameraIndex);
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _cameraController?.dispose();
    _laserController.dispose();
    super.dispose();
  }

  Future<void> _captureAndVerify() async {
    if (_isTakingPicture || _isScanning) return;

    try {
      String? photoPath;
      final controller = _cameraController;

      if (controller != null && controller.value.isInitialized && !controller.value.isTakingPicture) {
        setState(() => _isTakingPicture = true);
        final xFile = await controller.takePicture();
        photoPath = xFile.path;
      } else {
        // Fallback to system ImagePicker camera if live preview controller is unavailable
        final photo = await _picker.pickImage(
          source: ImageSource.camera,
          preferredCameraDevice: CameraDevice.front,
          imageQuality: 90,
        );
        photoPath = photo?.path;
      }

      if (mounted) {
        setState(() => _isTakingPicture = false);
      }

      if (photoPath == null) return;

      await _runVerification(photoPath);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _isTakingPicture = false;
        _isScanning = false;
        _errorMessage = 'Không thể chụp ảnh từ Camera: ${e.toString().replaceAll('Exception: ', '')}';
      });
    }
  }

  Future<void> _pickFromGalleryAndVerify() async {
    if (_isTakingPicture || _isScanning) return;
    try {
      final photo = await _picker.pickImage(
        source: ImageSource.gallery,
        imageQuality: 90,
      );
      if (photo == null) return;
      await _runVerification(photo.path);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _isScanning = false;
        _errorMessage = e.toString().replaceAll('Exception: ', '');
      });
    }
  }

  Future<void> _runVerification(String imagePath) async {
    setState(() {
      _capturedImagePath = imagePath;
      _isScanning = true;
      _errorMessage = null;
      _verificationResult = null;
    });

    try {
      // Run 1.5s laser scanning effect before completing
      await Future.delayed(const Duration(milliseconds: 1500));

      if (!mounted) return;

      final result = await context.read<DriverCubit>().verifyShiftFace(imagePath);

      if (!mounted) return;

      setState(() {
        _isScanning = false;
        _verificationResult = result;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _isScanning = false;
        _errorMessage = e.toString().replaceAll('Exception: ', '');
      });
    }
  }

  void _onDone() {
    Navigator.of(context).pop(_verificationResult?.isPassed == true);
  }

  void _onRetry() {
    setState(() {
      _capturedImagePath = null;
      _verificationResult = null;
      _errorMessage = null;
      _isScanning = false;
    });
    if (_cameraController == null || !_cameraController!.value.isInitialized) {
      _initLiveCamera(cameraIndex: _selectedCameraIndex);
    }
  }

  Widget _buildViewfinderContent() {
    if (_capturedImagePath != null) {
      return Image.file(
        File(_capturedImagePath!),
        fit: BoxFit.cover,
        width: 260,
        height: 350,
      );
    }

    final controller = _cameraController;
    if (controller != null && controller.value.isInitialized) {
      final aspectRatio = controller.value.aspectRatio > 0 ? controller.value.aspectRatio : (4 / 3);
      return SizedBox(
        width: 260,
        height: 350,
        child: FittedBox(
          fit: BoxFit.cover,
          child: SizedBox(
            width: 260,
            height: 260 * aspectRatio,
            child: CameraPreview(controller),
          ),
        ),
      );
    }

    return Container(
      decoration: BoxDecoration(
        gradient: RadialGradient(
          colors: [
            GreenColors.surfaceDark,
            Colors.black.withValues(alpha: 0.8),
          ],
        ),
      ),
      padding: const EdgeInsets.symmetric(horizontal: 20),
      child: Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            if (_isInitializingCamera) ...[
              const SizedBox(
                width: 36,
                height: 36,
                child: CircularProgressIndicator(
                  strokeWidth: 3,
                  color: GreenColors.electricCyan,
                ),
              ),
              const SizedBox(height: 14),
              const Text(
                'Đang khởi tạo Camera trước...',
                textAlign: TextAlign.center,
                style: TextStyle(fontSize: 13, color: Colors.white70),
              ),
            ] else ...[
              Icon(
                Icons.face_retouching_natural_rounded,
                size: 68,
                color: GreenColors.electricCyan.withValues(alpha: 0.5),
              ),
              const SizedBox(height: 12),
              Text(
                widget.driverName,
                textAlign: TextAlign.center,
                style: const TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w600,
                  color: Colors.white70,
                ),
              ),
              const SizedBox(height: 6),
              Text(
                _cameraUnavailableReason ?? 'Nhấn nút bên dưới để chụp selfie',
                textAlign: TextAlign.center,
                style: const TextStyle(fontSize: 11, color: Colors.white54),
              ),
            ],
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final hasResult = _verificationResult != null;
    final isSuccess = _verificationResult?.isPassed == true;
    final isLiveReady = _cameraController != null && _cameraController!.value.isInitialized;

    return Scaffold(
      backgroundColor: Colors.black.withValues(alpha: 0.95),
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 24.0, vertical: 16.0),
          child: Column(
            children: [
              // Header
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  IconButton(
                    icon: const Icon(Icons.close, color: Colors.white70),
                    onPressed: () => Navigator.of(context).pop(false),
                  ),
                  const Expanded(
                    child: Text(
                      'Xác thực Khuôn mặt Bật ca',
                      textAlign: TextAlign.center,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.bold,
                        color: Colors.white,
                      ),
                    ),
                  ),
                  if (_cameras.length > 1 && _capturedImagePath == null)
                    IconButton(
                      icon: const Icon(Icons.cameraswitch_rounded, color: GreenColors.electricCyan),
                      tooltip: 'Đổi camera',
                      onPressed: _switchCamera,
                    )
                  else
                    const SizedBox(width: 48),
                ],
              ),
              const SizedBox(height: 12),

              // Instruction text
              Text(
                _isScanning
                    ? 'Đang so khớp sinh trắc học với ảnh KYC...'
                    : (hasResult
                        ? (isSuccess ? 'Xác thực khuôn mặt thành công!' : 'Khuôn mặt không trùng khớp!')
                        : (isLiveReady
                            ? 'Đưa khuôn mặt vào giữa khung hình và nhấn Chụp ảnh'
                            : 'Căn chỉnh khuôn mặt vào giữa khung hình và giữ yên')),
                style: TextStyle(
                  fontSize: 14,
                  fontWeight: FontWeight.w500,
                  color: hasResult
                      ? (isSuccess ? GreenColors.primaryEmerald : GreenColors.errorRed)
                      : GreenColors.textSecondary,
                ),
                textAlign: TextAlign.center,
              ),

              const SizedBox(height: 20),

              // Central Oval Viewfinder
              Expanded(
                child: Center(
                  child: SizedBox(
                    width: 260,
                    height: 350,
                    child: Stack(
                      alignment: Alignment.center,
                      children: [
                        // Viewfinder background (Live Camera Preview, Captured photo, or Placeholder)
                        ClipRRect(
                          borderRadius: const BorderRadius.all(Radius.elliptical(130, 175)),
                          child: Container(
                            width: 260,
                            height: 350,
                            color: GreenColors.surfaceDark,
                            child: _buildViewfinderContent(),
                          ),
                        ),

                        // Animated Laser Line (sweeping from top to bottom)
                        if (_isScanning)
                          ClipRRect(
                            borderRadius: const BorderRadius.all(Radius.elliptical(130, 175)),
                            child: AnimatedBuilder(
                              animation: _laserAnimation,
                              builder: (context, child) {
                                return Align(
                                  alignment: Alignment(0, (_laserAnimation.value * 2) - 1),
                                  child: Container(
                                    height: 3,
                                    width: 260,
                                    decoration: BoxDecoration(
                                      color: GreenColors.electricCyan,
                                      boxShadow: [
                                        BoxShadow(
                                          color: GreenColors.electricCyan,
                                          blurRadius: 16,
                                          spreadRadius: 4,
                                        ),
                                        BoxShadow(
                                          color: Colors.white,
                                          blurRadius: 6,
                                          spreadRadius: 1,
                                        ),
                                      ],
                                    ),
                                  ),
                                );
                              },
                            ),
                          ),

                        // Oval Glowing Cyan Border
                        IgnorePointer(
                          child: Container(
                            width: 260,
                            height: 350,
                            decoration: BoxDecoration(
                              borderRadius: const BorderRadius.all(Radius.elliptical(130, 175)),
                              border: Border.all(
                                color: hasResult
                                    ? (isSuccess ? GreenColors.primaryEmerald : GreenColors.errorRed)
                                    : GreenColors.electricCyan,
                                width: 3,
                              ),
                              boxShadow: [
                                BoxShadow(
                                  color: hasResult
                                      ? (isSuccess
                                          ? GreenColors.primaryEmerald.withValues(alpha: 0.5)
                                          : GreenColors.errorRed.withValues(alpha: 0.5))
                                      : GreenColors.electricCyan.withValues(alpha: 0.4),
                                  blurRadius: 24,
                                  spreadRadius: 2,
                                ),
                              ],
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),

              const SizedBox(height: 16),

              // Result Card or Action Buttons
              if (hasResult) ...[
                Container(
                  padding: const EdgeInsets.all(16),
                  decoration: BoxDecoration(
                    color: isSuccess
                        ? GreenColors.primaryEmerald.withValues(alpha: 0.15)
                        : GreenColors.errorRed.withValues(alpha: 0.15),
                    borderRadius: BorderRadius.circular(16),
                    border: Border.all(
                      color: isSuccess ? GreenColors.primaryEmerald : GreenColors.errorRed,
                      width: 1.2,
                    ),
                  ),
                  child: Column(
                    children: [
                      Row(
                        children: [
                          Icon(
                            isSuccess ? Icons.check_circle_rounded : Icons.error_outline_rounded,
                            color: isSuccess ? GreenColors.primaryEmerald : GreenColors.errorRed,
                            size: 24,
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  isSuccess ? 'Xác thực sinh trắc học thành công!' : 'Xác thực không đạt',
                                  style: TextStyle(
                                    fontWeight: FontWeight.bold,
                                    fontSize: 14,
                                    color: isSuccess ? GreenColors.primaryEmerald : GreenColors.errorRed,
                                  ),
                                ),
                                const SizedBox(height: 2),
                                Text(
                                  isSuccess
                                      ? 'Độ tương đồng: ${(_verificationResult!.similarityScore * 100).toStringAsFixed(1)}% (Chuẩn ≥ 75.0%)'
                                      : (_verificationResult!.message != null && _verificationResult!.message!.isNotEmpty
                                          ? _verificationResult!.message!
                                          : 'Độ tương đồng: ${(_verificationResult!.similarityScore * 100).toStringAsFixed(1)}% (< 75.0%). Khuôn mặt không khớp ảnh KYC.'),
                                  style: const TextStyle(fontSize: 12, color: Colors.white70),
                                ),
                              ],
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 14),
                if (isSuccess)
                  GreenButton(
                    label: 'Bắt đầu Ca Trực Tuyến',
                    icon: Icons.check,
                    onPressed: _onDone,
                  )
                else
                  Row(
                    children: [
                      Expanded(
                        child: GreenButton(
                          label: 'Thoát',
                          variant: GreenButtonVariant.secondary,
                          onPressed: () => Navigator.of(context).pop(false),
                        ),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: GreenButton(
                          label: 'Chụp lại',
                          icon: Icons.refresh_rounded,
                          variant: GreenButtonVariant.danger,
                          onPressed: _onRetry,
                        ),
                      ),
                    ],
                  ),
              ] else if (_errorMessage != null) ...[
                Container(
                  padding: const EdgeInsets.all(14),
                  decoration: BoxDecoration(
                    color: GreenColors.errorRed.withValues(alpha: 0.15),
                    borderRadius: BorderRadius.circular(14),
                    border: Border.all(color: GreenColors.errorRed),
                  ),
                  child: Row(
                    children: [
                      const Icon(Icons.warning_amber_rounded, color: GreenColors.errorRed),
                      const SizedBox(width: 10),
                      Expanded(
                        child: Text(
                          _errorMessage!,
                          style: const TextStyle(color: Colors.white, fontSize: 13),
                        ),
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 14),
                Row(
                  children: [
                    Expanded(
                      child: GreenButton(
                        label: 'Chọn ảnh mẫu',
                        icon: Icons.photo_library_rounded,
                        variant: GreenButtonVariant.secondary,
                        onPressed: _pickFromGalleryAndVerify,
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: GreenButton(
                        label: 'Thử lại',
                        icon: Icons.refresh_rounded,
                        onPressed: _onRetry,
                      ),
                    ),
                  ],
                ),
              ] else ...[
                // Trigger Capture Button
                GreenButton(
                  label: _isScanning
                      ? 'Đang phân tích khuôn mặt...'
                      : (_isTakingPicture ? 'Đang chụp ảnh...' : 'Chụp ảnh & Xác thực ca'),
                  icon: Icons.camera_alt_rounded,
                  isLoading: _isScanning || _isTakingPicture,
                  onPressed: (_isScanning || _isTakingPicture || _isInitializingCamera)
                      ? null
                      : _captureAndVerify,
                ),
                if (!_isScanning && !_isTakingPicture) ...[
                  const SizedBox(height: 8),
                  TextButton.icon(
                    onPressed: _pickFromGalleryAndVerify,
                    icon: const Icon(Icons.photo_library_outlined, size: 16, color: Colors.white60),
                    label: const Text(
                      'Hoặc chọn ảnh chân dung từ Thư viện',
                      style: TextStyle(fontSize: 12, color: Colors.white60),
                    ),
                  ),
                ],
              ],
              const SizedBox(height: 8),
            ],
          ),
        ),
      ),
    );
  }
}
