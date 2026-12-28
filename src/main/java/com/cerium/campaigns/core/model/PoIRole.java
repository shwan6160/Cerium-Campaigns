package com.cerium.campaigns.core.model;

/**
 * Mode-specific role component attached to a geographic PoI.
 * A single PoI may carry one or more distinct roles without duplicating spatial data.
 */
public sealed interface PoIRole permits ConquestPoint {

    String roleType();
}
