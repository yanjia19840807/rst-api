package com.cmacgm.gbs.rst.api.domainhead.api.dto;

import java.util.List;

/**
 * One position the Center Role picker can bind as a Domain Head.
 *
 * @param id Timesheet or MyHR position id
 * @param roles roles stored on that position
 * @param occupantName current occupants, joined when several people share it
 */
public record CenterPositionView(String id, List<String> roles, String occupantName) {
}
