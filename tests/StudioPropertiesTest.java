package com.sbr.avatar;
public final class StudioPropertiesTest{
 public static void main(String[] args){if(StudioProperties.zoom(0)!=50||StudioProperties.zoom(900)!=350||StudioProperties.zoom(125)!=125||StudioProperties.frame(-1)!=0||StudioProperties.frame(4)!=3||!StudioProperties.bounds(1,2,3,4).equals("X 1.0 · Y 2.0\nW 3.0 · H 4.0"))throw new AssertionError();System.out.println("StudioPropertiesTest passed");}
}
