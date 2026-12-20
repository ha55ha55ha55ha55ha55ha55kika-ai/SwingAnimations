package com.kitkatvisuals.render;

/** Добавляется миксином к LivingEntityRenderState: «эта сущность друг, и подсветка друзей для неё активна». */
public interface FriendStateAccess {
    boolean kitkat$isFriend();

    void kitkat$setFriend(boolean v);
}
