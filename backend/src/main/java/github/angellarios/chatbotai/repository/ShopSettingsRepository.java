package github.angellarios.chatbotai.repository;

import github.angellarios.chatbotai.model.ShopSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShopSettingsRepository extends JpaRepository<ShopSettingsEntity, Short> {

    /** For the seed: creates the row only when it is missing, never overwrites what the admin changed. */
    @Modifying(clearAutomatically = true)
    @Query(value = "insert into shop_settings (shop_settings_id, name) values (1, :name) on conflict do nothing", nativeQuery = true)
    int insertIfMissing(@Param("name") String name);
}
