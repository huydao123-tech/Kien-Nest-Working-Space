package com.cowork.business.service;

import com.cowork.business.exception.NotFoundException;
import com.cowork.dataaccess.repository.AddonRepository;
import com.cowork.dataaccess.repository.MenuItemRepository;
import com.cowork.dataaccess.repository.SpaceResourceRepository;
import com.cowork.dataaccess.repository.ZoneRepository;
import com.cowork.dto.Actor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** FR-AUTH-04 cho các màn hình quản trị danh mục: quản lý của một chi nhánh chỉ sửa được danh mục của chi nhánh đó. */
@Component
@Transactional(readOnly = true)
public class BranchGuard {

    private final ZoneRepository zones;
    private final SpaceResourceRepository resources;
    private final AddonRepository addons;
    private final MenuItemRepository menuItems;

    public BranchGuard(ZoneRepository zones, SpaceResourceRepository resources, AddonRepository addons, MenuItemRepository menuItems) {
        this.zones = zones;
        this.resources = resources;
        this.addons = addons;
        this.menuItems = menuItems;
    }

    public void branch(Actor actor, Long branchId) {
        BranchAccess.require(actor, branchId);
    }

    /** {@code zoneId} rỗng (vị trí chưa gán khu vực) thì chỉ nhân viên toàn hệ thống được thao tác. */
    public void zone(Actor actor, Long zoneId) {
        Long branchId = zoneId == null ? null
                : zones.findById(zoneId).orElseThrow(() -> new NotFoundException("Khu vực", zoneId)).getBranch().getId();
        BranchAccess.require(actor, branchId);
    }

    public void resource(Actor actor, Long resourceId) {
        BranchAccess.require(actor, resources.findById(resourceId).orElseThrow(() -> new NotFoundException("Vị trí", resourceId)));
    }

    public void addon(Actor actor, Long addonId) {
        BranchAccess.require(actor, addons.findById(addonId).orElseThrow(() -> new NotFoundException("Add-on", addonId)).getBranch().getId());
    }

    public void menuItem(Actor actor, Long menuItemId) {
        BranchAccess.require(actor, menuItems.findById(menuItemId).orElseThrow(() -> new NotFoundException("Món", menuItemId)).getBranch().getId());
    }
}
