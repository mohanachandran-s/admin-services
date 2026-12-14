/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package io.mosip.pms.device.response.dto;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import io.mosip.mergedadmin.common.search.ColumnCodeValue;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class FilterResponseCodeDto {

	private List<ColumnCodeValue> filters;
}