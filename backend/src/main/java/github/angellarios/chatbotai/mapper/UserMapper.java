package github.angellarios.chatbotai.mapper;

import github.angellarios.chatbotai.dto.response.UserResponse;
import github.angellarios.chatbotai.model.UserEntity;
import org.springframework.stereotype.Component;

@Component
public class UserMapper {

    public UserResponse toResponse(UserEntity user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRole(),
                user.isActive(),
                user.isMustChangePassword(),
                user.getLastLoginAt(),
                user.getCreatedAt());
    }
}
