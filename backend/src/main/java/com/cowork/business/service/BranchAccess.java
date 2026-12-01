package com.cowork.business.service;

import com.cowork.business.exception.ForbiddenException;
import com.cowork.dataaccess.entity.Branch;
import com.cowork.dataaccess.entity.SpaceResource;
import com.cowork.dto.Actor;

/**
 * FR-AUTH-04: nhân viên được gán chi nhánh chỉ thao tác dữ liệu của chi nhánh đó; nhân viên không gán chi nhánh
 * (quản trị toàn hệ thống) thao tác được mọi chi nhánh. Khách không bị xét ở đây.
 */
final class BranchAccess {

    private BranchAccess() {
    }

    static void require(Actor actor, Long branchId) {
        if (!actor.isStaff() || actor.branchId() == null) {
            return;
        }
        if (!actor.branchId().equals(branchId)) {
            throw new ForbiddenException("BRANCH_FORBIDDEN", "Dữ liệu thuộc chi nhánh khác, bạn không có quyền thao tác");
        }
    }

    static void require(Actor actor, SpaceResource resource) {
        Branch branch = branchOf(resource);
        require(actor, branch == null ? null : branch.getId());
    }

    /** Chi nhánh chứa vị trí; rỗng nếu vị trí chưa được gán khu vực. */
    static Branch branchOf(SpaceResource resource) {
        return resource.getZone() == null ? null : resource.getZone().getBranch();
    }
}
