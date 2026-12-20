package com.bridge360.relocation;

public record RelocationItem(long id, long applicationId, Long itemOrder, String title, Boolean competed) {
}
