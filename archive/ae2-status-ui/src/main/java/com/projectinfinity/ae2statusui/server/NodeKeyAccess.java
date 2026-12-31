package com.projectinfinity.ae2statusui.server;

import appeng.api.stacks.AEKey;

/** Added to AE2's CraftingTreeNode by CraftingTreeNodeMixin: the item the node asks for. */
public interface NodeKeyAccess {
    AEKey ae2statusui$what();
}
