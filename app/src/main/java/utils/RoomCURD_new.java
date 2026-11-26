package utils;

import roomCURD.RoomGetAllUsers;
import roomCURD.RoomInstall;
import roomCURD.RoomUpdate;

public class RoomCURD_new {
    public RoomGetAllUsers roomGetAllUsers;
    public RoomInstall roomInstall;
    public RoomUpdate roomUpdate;

    public RoomGetAllUsers getRoomGetAllUsers() {
        return roomGetAllUsers;
    }

    public void setRoomGetAllUsers(RoomGetAllUsers roomGetAllUsers) {
        this.roomGetAllUsers = roomGetAllUsers;
    }

    public RoomInstall getRoomInstall() {
        return roomInstall;
    }

    public void setRoomInstall(RoomInstall roomInstall) {
        this.roomInstall = roomInstall;
    }

    public RoomUpdate getRoomUpdate() {
        return roomUpdate;
    }

    public void setRoomUpdate(RoomUpdate roomUpdate) {
        this.roomUpdate = roomUpdate;
    }

    public RoomCURD_new(){
        roomGetAllUsers = new RoomGetAllUsers();
        roomInstall = new RoomInstall();
        roomUpdate = new RoomUpdate();
    }
    public void CURD_init(){
        roomGetAllUsers = new RoomGetAllUsers();
        roomInstall = new RoomInstall();
        roomUpdate = new RoomUpdate();
    }
}
