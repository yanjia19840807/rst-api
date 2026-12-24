package com.cmacgm.gbs.rst.api.workforce;

/**
 * One occupied Agent seat that reports to a Toolkit Supervisor position.
 *
 * @param ccgid agent identity
 * @param name display name
 * @param positionId occupied Agent position
 */
public record ScopeAgent(String ccgid, String name, String positionId) {
}
