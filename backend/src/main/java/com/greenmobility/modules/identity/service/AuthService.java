package com.greenmobility.modules.identity.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenmobility.common.exception.BadRequestException;
import com.greenmobility.common.exception.ResourceNotFoundException;
import com.greenmobility.common.platform.domain.AuditLog;
import com.greenmobility.common.platform.repository.AuditLogRepository;
import com.greenmobility.common.security.JwtTokenProvider;
import com.greenmobility.modules.drivervehicle.service.DriverPublicService;
import com.greenmobility.modules.identity.dto.AuthResponse;
import com.greenmobility.modules.identity.dto.LoginRequest;
import com.greenmobility.modules.identity.dto.RegisterRequest;
import com.greenmobility.modules.identity.dto.UserResponse;
import com.greenmobility.modules.identity.entity.Role;
import com.greenmobility.modules.identity.entity.User;
import com.greenmobility.modules.identity.entity.UserStatus;
import com.greenmobility.modules.identity.repository.UserRepository;
import com.greenmobility.modules.ledger.api.LedgerModuleApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final DriverPublicService driverPublicService;
    private final LedgerModuleApi ledgerModuleApi;

    @Autowired(required = false)
    private AuditLogRepository auditLogRepository;

    @Autowired(required = false)
    private ObjectMapper objectMapper;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtTokenProvider tokenProvider,
                       DriverPublicService driverPublicService) {
        this(userRepository, passwordEncoder, tokenProvider, driverPublicService, null);
    }

    @Autowired
    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       JwtTokenProvider tokenProvider,
                       DriverPublicService driverPublicService,
                       @Autowired(required = false) LedgerModuleApi ledgerModuleApi) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenProvider = tokenProvider;
        this.driverPublicService = driverPublicService;
        this.ledgerModuleApi = ledgerModuleApi;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (request.getRole() != Role.ROLE_CUSTOMER && request.getRole() != Role.ROLE_DRIVER) {
            throw new BadRequestException("Vai trò đăng ký không hợp lệ. Chỉ chấp nhận ROLE_CUSTOMER hoặc ROLE_DRIVER");
        }

        if (userRepository.existsByPhoneNumber(request.getPhoneNumber())) {
            throw new BadRequestException("Số điện thoại này đã được đăng ký trong hệ thống");
        }

        if (request.getEmail() != null && !request.getEmail().isBlank() && userRepository.existsByEmail(request.getEmail())) {
            throw new BadRequestException("Email này đã được sử dụng");
        }

        User user = new User(
                request.getPhoneNumber(),
                request.getEmail(),
                passwordEncoder.encode(request.getPassword()),
                request.getFullName(),
                request.getRole()
        );

        User savedUser = userRepository.save(user);
        if (ledgerModuleApi != null) {
            ledgerModuleApi.provisionUserWallets(savedUser.getId(), savedUser.getRole() == Role.ROLE_DRIVER);
        }

        String token = tokenProvider.generateToken(savedUser.getId(), savedUser.getPhoneNumber(), savedUser.getRole().name());
        String refreshToken = tokenProvider.generateRefreshToken(savedUser.getId(), savedUser.getPhoneNumber());

        return new AuthResponse(
                savedUser.getId(),
                savedUser.getPhoneNumber(),
                savedUser.getFullName(),
                savedUser.getRole().name(),
                token,
                refreshToken,
                tokenProvider.getExpirationSeconds(),
                null
        );
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByPhoneNumber(request.getPhoneNumber())
                .orElseThrow(() -> new BadCredentialsException("Số điện thoại hoặc mật khẩu không chính xác"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw new BadCredentialsException("Số điện thoại hoặc mật khẩu không chính xác");
        }

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BadRequestException(buildSuspendedMessage(user.getId()));
        }

        String token = tokenProvider.generateToken(user.getId(), user.getPhoneNumber(), user.getRole().name());
        String refreshToken = tokenProvider.generateRefreshToken(user.getId(), user.getPhoneNumber());

        String kycStatus = null;
        if (user.getRole() == Role.ROLE_DRIVER) {
            kycStatus = driverPublicService.getKycStatusByUserId(user.getId()).orElse(null);
        }

        return new AuthResponse(
                user.getId(),
                user.getPhoneNumber(),
                user.getFullName(),
                user.getRole().name(),
                token,
                refreshToken,
                tokenProvider.getExpirationSeconds(),
                kycStatus
        );
    }

    @Transactional(readOnly = true)
    public AuthResponse refreshToken(com.greenmobility.modules.identity.dto.RefreshTokenRequest request) {
        if (!tokenProvider.validateRefreshToken(request.getRefreshToken())) {
            throw new BadRequestException("Refresh token không hợp lệ hoặc đã hết hạn");
        }

        UUID userId = tokenProvider.getUserIdFromToken(request.getRefreshToken());
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Người dùng không tồn tại"));

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BadRequestException(buildSuspendedMessage(user.getId()));
        }

        String newToken = tokenProvider.generateToken(user.getId(), user.getPhoneNumber(), user.getRole().name());
        String newRefreshToken = tokenProvider.generateRefreshToken(user.getId(), user.getPhoneNumber());

        String kycStatus = null;
        if (user.getRole() == Role.ROLE_DRIVER) {
            kycStatus = driverPublicService.getKycStatusByUserId(user.getId()).orElse(null);
        }

        return new AuthResponse(
                user.getId(),
                user.getPhoneNumber(),
                user.getFullName(),
                user.getRole().name(),
                newToken,
                newRefreshToken,
                tokenProvider.getExpirationSeconds(),
                kycStatus
        );
    }

    @Transactional(readOnly = true)
    public UserResponse getUserProfile(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng với ID: " + userId));

        return new UserResponse(
                user.getId(),
                user.getPhoneNumber(),
                user.getEmail(),
                user.getFullName(),
                user.getAvatarUrl(),
                user.getRole().name(),
                user.getStatus().name(),
                user.getCreatedAt()
        );
    }

    private String buildSuspendedMessage(UUID userId) {
        String reason = null;
        if (auditLogRepository != null && userId != null) {
            try {
                List<AuditLog> logs = auditLogRepository
                        .findByTargetTypeAndTargetIdOrderByCreatedAtDesc("User", userId.toString(), PageRequest.of(0, 5))
                        .getContent();
                for (AuditLog log : logs) {
                    if ("FRAUD_LOCK_DRIVER_ACCOUNT".equals(log.getAction())
                            || "FRAUD_LOCK_AND_FREEZE".equals(log.getAction())) {
                        String afterJson = log.getAfterState();
                        if (afterJson != null && !afterJson.isBlank()) {
                            ObjectMapper mapper = objectMapper != null ? objectMapper : new ObjectMapper();
                            JsonNode node = mapper.readTree(afterJson);
                            if (node.hasNonNull("reason") && !node.get("reason").asText().isBlank()) {
                                reason = node.get("reason").asText().trim();
                                break;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (reason != null && !reason.isEmpty()) {
            return "Tài khoản của bạn đã bị tạm khóa.\nLý do: " + reason
                    + "\nVui lòng liên hệ quản trị viên để được hỗ trợ mở khóa.";
        }
        return "Tài khoản của bạn đã bị tạm khóa hoặc tạm ngưng hoạt động. Vui lòng liên hệ quản trị viên để được hỗ trợ.";
    }
}
