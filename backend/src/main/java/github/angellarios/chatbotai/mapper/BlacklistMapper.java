package github.angellarios.chatbotai.mapper;

import github.angellarios.chatbotai.dto.response.BlockedEntryResponse;
import github.angellarios.chatbotai.model.BlockedCustomerEntity;
import org.springframework.stereotype.Component;

@Component
public class BlacklistMapper {

    public BlockedEntryResponse toResponse(BlockedCustomerEntity blocked) {
        return new BlockedEntryResponse(
                blocked.getId(), blocked.getWaNumber(), blocked.getName(), blocked.getReason(), blocked.getCustomerId(), blocked.getCreatedAt());
    }
}
