package jp.co.sss.lms.service;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.validation.BindingResult;

import jp.co.sss.lms.dto.AttendanceManagementDto;
import jp.co.sss.lms.dto.LoginUserDto;
import jp.co.sss.lms.entity.TStudentAttendance;
import jp.co.sss.lms.enums.AttendanceStatusEnum;
import jp.co.sss.lms.form.AttendanceForm;
import jp.co.sss.lms.form.DailyAttendanceForm;
import jp.co.sss.lms.mapper.TStudentAttendanceMapper;
import jp.co.sss.lms.util.AttendanceUtil;
import jp.co.sss.lms.util.Constants;
import jp.co.sss.lms.util.DateUtil;
import jp.co.sss.lms.util.LoginUserUtil;
import jp.co.sss.lms.util.MessageUtil;
import jp.co.sss.lms.util.TrainingTime;

/**
 * 勤怠情報（受講生入力）サービス
 * 
 * @author 東京ITスクール
 * @author 濱邊
 * Task.25
 */
@Service
public class StudentAttendanceService {

	@Autowired
	private DateUtil dateUtil;
	@Autowired
	private AttendanceUtil attendanceUtil;
	@Autowired
	private MessageUtil messageUtil;
	@Autowired
	private LoginUserUtil loginUserUtil;
	@Autowired
	private LoginUserDto loginUserDto;
	@Autowired
	private TStudentAttendanceMapper tStudentAttendanceMapper;

	/**
	 * 勤怠一覧情報取得
	 * 
	 * @param courseId
	 * @param lmsUserId
	 * @return 勤怠管理画面用DTOリスト
	 */
	public List<AttendanceManagementDto> getAttendanceManagement(Integer courseId,
			Integer lmsUserId) {

		// 勤怠管理リストの取得
		List<AttendanceManagementDto> attendanceManagementDtoList = tStudentAttendanceMapper
				.getAttendanceManagement(courseId, lmsUserId, Constants.DB_FLG_FALSE);
		for (AttendanceManagementDto dto : attendanceManagementDtoList) {
			// 中抜け時間を設定
			if (dto.getBlankTime() != null) {
				TrainingTime blankTime = attendanceUtil.calcBlankTime(dto.getBlankTime());
				dto.setBlankTimeValue(String.valueOf(blankTime));
			}
			// 遅刻早退区分判定
			AttendanceStatusEnum statusEnum = AttendanceStatusEnum.getEnum(dto.getStatus());
			if (statusEnum != null) {
				dto.setStatusDispName(statusEnum.name);
			}
		}

		return attendanceManagementDtoList;
	}

	/**
	 * 過去日の勤怠未入力チェック
	 * 
	 * Task.25 過去日の勤怠未入力チェック
	 *
	 * @author 濱邊樹 - Task.25
	 * @return 過去日に未入力がある場合true
	 */

	public Boolean notEnterCheck() {
		// 日付フォーマットを設定
		SimpleDateFormat simpleDateFormat = new SimpleDateFormat("yyyy/MM/dd");
		// 現在日付を取得	    
		Date trainingDate = dateUtil.stringToDate(simpleDateFormat.format(new Date()), "yyyy/MM/dd");

		Integer notEnterCount = tStudentAttendanceMapper.notEnterCount(
				loginUserUtil.getLoginUserDto().getLmsUserId(),
				Constants.DB_FLG_FALSE,
				trainingDate);

		return notEnterCount != null && notEnterCount > 0;
	}

	/**
	 * 出退勤更新前のチェック
	 * 
	 * @param attendanceType
	 * @return エラーメッセージ
	 */
	public String punchCheck(Short attendanceType) {
		Date trainingDate = attendanceUtil.getTrainingDate();
		// 権限チェック
		if (!loginUserUtil.isStudent()) {
			return messageUtil.getMessage(Constants.VALID_KEY_AUTHORIZATION);
		}
		// 研修日チェック
		if (!attendanceUtil.isWorkDay(loginUserDto.getCourseId(), trainingDate)) {
			return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_NOTWORKDAY);
		}
		// 登録情報チェック
		TStudentAttendance tStudentAttendance = tStudentAttendanceMapper
				.findByLmsUserIdAndTrainingDate(loginUserDto.getLmsUserId(), trainingDate,
						Constants.DB_FLG_FALSE);
		switch (attendanceType) {
		case Constants.CODE_VAL_ATWORK:
			if (tStudentAttendance != null
					&& !tStudentAttendance.getTrainingStartTime().equals("")) {
				// 本日の勤怠情報は既に入力されています。直接編集してください。
				return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_PUNCHALREADYEXISTS);
			}
			break;
		case Constants.CODE_VAL_LEAVING:
			if (tStudentAttendance == null
					|| tStudentAttendance.getTrainingStartTime().equals("")) {
				// 出勤情報がないため退勤情報を入力出来ません。
				return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_PUNCHINEMPTY);
			}
			if (!tStudentAttendance.getTrainingEndTime().equals("")) {
				// 本日の勤怠情報は既に入力されています。直接編集してください。
				return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_PUNCHALREADYEXISTS);
			}
			TrainingTime trainingStartTime = new TrainingTime(
					tStudentAttendance.getTrainingStartTime());
			TrainingTime trainingEndTime = new TrainingTime();
			if (trainingStartTime.compareTo(trainingEndTime) > 0) {
				// 退勤時刻は出勤時刻より後でなければいけません。
				return messageUtil.getMessage(Constants.VALID_KEY_ATTENDANCE_TRAININGTIMERANGE);
			}
			break;
		}
		return null;
	}

	/**
	 * 出勤ボタン処理
	 * 
	 * @return 完了メッセージ
	 */
	public String setPunchIn() {
		// 当日日付
		Date date = new Date();
		// 本日の研修日
		Date trainingDate = attendanceUtil.getTrainingDate();
		// 現在の研修時刻
		TrainingTime trainingStartTime = new TrainingTime();
		// 遅刻早退ステータス
		AttendanceStatusEnum attendanceStatusEnum = attendanceUtil.getStatus(trainingStartTime,
				null);
		// 研修日の勤怠情報取得
		TStudentAttendance tStudentAttendance = tStudentAttendanceMapper
				.findByLmsUserIdAndTrainingDate(loginUserDto.getLmsUserId(), trainingDate,
						Constants.DB_FLG_FALSE);
		if (tStudentAttendance == null) {
			// 登録処理
			tStudentAttendance = new TStudentAttendance();
			tStudentAttendance.setLmsUserId(loginUserDto.getLmsUserId());
			tStudentAttendance.setTrainingDate(trainingDate);
			tStudentAttendance.setTrainingStartTime(trainingStartTime.toString());
			tStudentAttendance.setTrainingEndTime("");
			tStudentAttendance.setStatus(attendanceStatusEnum.code);
			tStudentAttendance.setNote("");
			tStudentAttendance.setAccountId(loginUserDto.getAccountId());
			tStudentAttendance.setDeleteFlg(Constants.DB_FLG_FALSE);
			tStudentAttendance.setFirstCreateUser(loginUserDto.getLmsUserId());
			tStudentAttendance.setFirstCreateDate(date);
			tStudentAttendance.setLastModifiedUser(loginUserDto.getLmsUserId());
			tStudentAttendance.setLastModifiedDate(date);
			tStudentAttendance.setBlankTime(null);
			tStudentAttendanceMapper.insert(tStudentAttendance);
		} else {
			// 更新処理
			tStudentAttendance.setTrainingStartTime(trainingStartTime.toString());
			tStudentAttendance.setStatus(attendanceStatusEnum.code);
			tStudentAttendance.setDeleteFlg(Constants.DB_FLG_FALSE);
			tStudentAttendance.setLastModifiedUser(loginUserDto.getLmsUserId());
			tStudentAttendance.setLastModifiedDate(date);
			tStudentAttendanceMapper.update(tStudentAttendance);
		}
		// 完了メッセージ
		return messageUtil.getMessage(Constants.PROP_KEY_ATTENDANCE_UPDATE_NOTICE);
	}

	/**
	 * 退勤ボタン処理
	 * 
	 * @return 完了メッセージ
	 */
	public String setPunchOut() {
		// 当日日付
		Date date = new Date();
		// 本日の研修日
		Date trainingDate = attendanceUtil.getTrainingDate();
		// 研修日の勤怠情報取得
		TStudentAttendance tStudentAttendance = tStudentAttendanceMapper
				.findByLmsUserIdAndTrainingDate(loginUserDto.getLmsUserId(), trainingDate,
						Constants.DB_FLG_FALSE);
		// 出退勤時刻
		TrainingTime trainingStartTime = new TrainingTime(
				tStudentAttendance.getTrainingStartTime());
		TrainingTime trainingEndTime = new TrainingTime();
		// 遅刻早退ステータス
		AttendanceStatusEnum attendanceStatusEnum = attendanceUtil.getStatus(trainingStartTime,
				trainingEndTime);
		// 更新処理
		tStudentAttendance.setTrainingEndTime(trainingEndTime.toString());
		tStudentAttendance.setStatus(attendanceStatusEnum.code);
		tStudentAttendance.setDeleteFlg(Constants.DB_FLG_FALSE);
		tStudentAttendance.setLastModifiedUser(loginUserDto.getLmsUserId());
		tStudentAttendance.setLastModifiedDate(date);
		tStudentAttendanceMapper.update(tStudentAttendance);
		// 完了メッセージ
		return messageUtil.getMessage(Constants.PROP_KEY_ATTENDANCE_UPDATE_NOTICE);
	}

	/**
	 * 勤怠フォームへ設定
	 * 
	 * @param attendanceManagementDtoList
	 * @return 勤怠編集フォーム
	 */
	public AttendanceForm setAttendanceForm(
			List<AttendanceManagementDto> attendanceManagementDtoList) {

		AttendanceForm attendanceForm = new AttendanceForm();
		attendanceForm.setAttendanceList(new ArrayList<DailyAttendanceForm>());
		attendanceForm.setLmsUserId(loginUserDto.getLmsUserId());
		attendanceForm.setUserName(loginUserDto.getUserName());
		attendanceForm.setLeaveFlg(loginUserDto.getLeaveFlg());
		attendanceForm.setBlankTimes(attendanceUtil.setBlankTime());
		
		// 時間プルダウンの設定
		attendanceForm.setHourMap(attendanceUtil.getHourMap());
		// 分プルダウンの設定
		attendanceForm.setMinuteMap(attendanceUtil.getMinuteMap());		
		// 途中退校している場合のみ設定
		if (loginUserDto.getLeaveDate() != null) {
			attendanceForm
					.setLeaveDate(dateUtil.dateToString(loginUserDto.getLeaveDate(), "yyyy-MM-dd"));
			attendanceForm.setDispLeaveDate(
					dateUtil.dateToString(loginUserDto.getLeaveDate(), "yyyy年M月d日"));
		}

		// 勤怠管理リストの件数分、日次の勤怠フォームに移し替え
		for (AttendanceManagementDto attendanceManagementDto : attendanceManagementDtoList) {
			DailyAttendanceForm dailyAttendanceForm = new DailyAttendanceForm();
			dailyAttendanceForm
					.setStudentAttendanceId(attendanceManagementDto.getStudentAttendanceId());
			dailyAttendanceForm
					.setTrainingDate(dateUtil.toString(attendanceManagementDto.getTrainingDate()));
			dailyAttendanceForm
					.setTrainingStartTime(attendanceManagementDto.getTrainingStartTime());
			dailyAttendanceForm.setTrainingEndTime(attendanceManagementDto.getTrainingEndTime());
			// 出勤時間を時と分に分割
			if (attendanceManagementDto.getTrainingStartTime() != null
			        && !attendanceManagementDto.getTrainingStartTime().isEmpty()) {
			    String[] startTime = attendanceManagementDto.getTrainingStartTime().split(":");
			    dailyAttendanceForm.setTrainingStartTimeHour(Integer.parseInt(startTime[0]));
			    dailyAttendanceForm.setTrainingStartTimeMinute(Integer.parseInt(startTime[1]));
			}

			// 退勤時間を時と分に分割
			if (attendanceManagementDto.getTrainingEndTime() != null
			        && !attendanceManagementDto.getTrainingEndTime().isEmpty()) {
			    String[] endTime = attendanceManagementDto.getTrainingEndTime().split(":");
			    dailyAttendanceForm.setTrainingEndTimeHour(Integer.parseInt(endTime[0]));
			    dailyAttendanceForm.setTrainingEndTimeMinute(Integer.parseInt(endTime[1]));
			}
			if (attendanceManagementDto.getBlankTime() != null) {
				dailyAttendanceForm.setBlankTime(attendanceManagementDto.getBlankTime());
				dailyAttendanceForm.setBlankTimeValue(String.valueOf(
						attendanceUtil.calcBlankTime(attendanceManagementDto.getBlankTime())));
			}
			// ステータス
			if (attendanceManagementDto.getStatus() != null) {
			    dailyAttendanceForm.setStatus(String.valueOf(attendanceManagementDto.getStatus()));
			}
			dailyAttendanceForm.setNote(attendanceManagementDto.getNote());
			dailyAttendanceForm.setSectionName(attendanceManagementDto.getSectionName());
			dailyAttendanceForm.setIsToday(attendanceManagementDto.getIsToday());
			dailyAttendanceForm.setDispTrainingDate(dateUtil
					.dateToString(attendanceManagementDto.getTrainingDate(), "yyyy年M月d日(E)"));
			dailyAttendanceForm.setStatusDispName(attendanceManagementDto.getStatusDispName());

			attendanceForm.getAttendanceList().add(dailyAttendanceForm);
		}

		return attendanceForm;
	}
	
	/**
	 * 時間と分を時刻形式に変換
	 * @author 濱邊樹 - Task.26
	 * @author 濱邊樹 - Task.27
	 * @param attendanceForm 勤怠フォーム
	 */
	public void formatConversion(AttendanceForm attendanceForm) {

	    for (DailyAttendanceForm dailyAttendanceForm : attendanceForm.getAttendanceList()) {

	    	// 出勤時間の変換
	    	if (dailyAttendanceForm.getTrainingStartTimeHour() != null
	    	        && dailyAttendanceForm.getTrainingStartTimeMinute() != null) {
	    	    dailyAttendanceForm.setTrainingStartTime(String.format("%02d:%02d",
	    	            dailyAttendanceForm.getTrainingStartTimeHour(),
	    	            dailyAttendanceForm.getTrainingStartTimeMinute()));
	    	} else {
	    	    dailyAttendanceForm.setTrainingStartTime("");
	    	}

	    	// 退勤時間の変換
	    	if (dailyAttendanceForm.getTrainingEndTimeHour() != null
	    	        && dailyAttendanceForm.getTrainingEndTimeMinute() != null) {
	    	    dailyAttendanceForm.setTrainingEndTime(String.format("%02d:%02d",
	    	            dailyAttendanceForm.getTrainingEndTimeHour(),
	    	            dailyAttendanceForm.getTrainingEndTimeMinute()));
	    	} else {
	    	    dailyAttendanceForm.setTrainingEndTime("");
	    	}
	    }
	}

	/**
	 * 勤怠更新時の入力チェック
	 *
	 * @author 濱邊樹 - Task.27
	 * @param attendanceForm 勤怠フォーム
	 * @param bindingResult 入力チェック結果
	 */
	public void updateInputCheck(AttendanceForm attendanceForm, BindingResult bindingResult) {

	    List<DailyAttendanceForm> attendanceList = attendanceForm.getAttendanceList();

	    for (int i = 0; i < attendanceList.size(); i++) {

	        DailyAttendanceForm dailyAttendanceForm = attendanceList.get(i);

	        String fieldPrefix = "attendanceList[" + i + "].";

	        Integer startHour = dailyAttendanceForm.getTrainingStartTimeHour();
	        Integer startMinute = dailyAttendanceForm.getTrainingStartTimeMinute();
	        Integer endHour = dailyAttendanceForm.getTrainingEndTimeHour();
	        Integer endMinute = dailyAttendanceForm.getTrainingEndTimeMinute();
	        Integer blankTime = dailyAttendanceForm.getBlankTime();

	        // 備考の文字数チェック
	        if (dailyAttendanceForm.getNote() != null
	                && dailyAttendanceForm.getNote().length() > 100) {
	            bindingResult.rejectValue(
	                    fieldPrefix + "note",
	                    Constants.VALID_KEY_MAXLENGTH,
	                    new String[] { "備考", "100" },
	                    null);
	        }

	     // 出勤時間の入力チェック（時・分の片方だけ入力されている場合）
	        if ((startHour == null) != (startMinute == null)) {
	            if (startHour == null) {
	                bindingResult.rejectValue(
	                        fieldPrefix + "trainingStartTimeHour",
	                        Constants.INPUT_INVALID,
	                        new String[] { "出勤時間" },
	                        null);
	            } else {
	                bindingResult.rejectValue(
	                        fieldPrefix + "trainingStartTimeMinute",
	                        Constants.INPUT_INVALID,
	                        new String[] { "出勤時間" },
	                        null);
	            }
	        }

	        // 退勤時間の入力チェック（時・分の片方だけ入力されている場合）
	        if ((endHour == null) != (endMinute == null)) {
	            if (endHour == null) {
	                bindingResult.rejectValue(
	                        fieldPrefix + "trainingEndTimeHour",
	                        Constants.INPUT_INVALID,
	                        new String[] { "退勤時間" },
	                        null);
	            } else {
	                bindingResult.rejectValue(
	                        fieldPrefix + "trainingEndTimeMinute",
	                        Constants.INPUT_INVALID,
	                        new String[] { "退勤時間" },
	                        null);
	            }
	        }

	        // 出勤・退勤時間が両方入力されているか判定
	        boolean isStartEmpty = startHour == null && startMinute == null;
	        boolean isEndEmpty = endHour == null && endMinute == null;

	        // 出勤時間が未入力で退勤時間が入力されている場合
	        if (isStartEmpty && !isEndEmpty) {
	            bindingResult.rejectValue(
	                    fieldPrefix + "trainingStartTimeHour",
	                    Constants.VALID_KEY_ATTENDANCE_PUNCHINEMPTY);
	        }

	        // 出勤・退勤時間が両方入力されている場合
	        if (!isStartEmpty && !isEndEmpty
	                && startHour != null && startMinute != null
	                && endHour != null && endMinute != null) {

	            TrainingTime startTime = new TrainingTime(startHour, startMinute);
	            TrainingTime endTime = new TrainingTime(endHour, endMinute);

	            // 出勤時間と退勤時間の前後関係チェック
	            if (startTime.compareTo(endTime) > 0) {
	                bindingResult.rejectValue(
	                        fieldPrefix + "trainingEndTimeHour",
	                        Constants.VALID_KEY_ATTENDANCE_TRAININGTIMERANGE,
	                        new String[] { String.valueOf(i + 1) },
	                        null);
	            }

	            // 中抜け時間が勤務時間を超えていないかチェック
	            if (blankTime != null && startTime.compareTo(endTime) <= 0) {

	                TrainingTime workingTime = endTime.subtract(startTime);
	                TrainingTime blankTimeValue = attendanceUtil.calcBlankTime(blankTime);

	                if (blankTimeValue.compareTo(workingTime) > 0) {
	                    bindingResult.rejectValue(
	                            fieldPrefix + "blankTime",
	                            Constants.VALID_KEY_ATTENDANCE_BLANKTIMEERROR);
	                }
	            }
	        }

	        // 出勤・退勤時間が未入力で中抜け時間が入力されている場合
	        if (isStartEmpty && isEndEmpty && blankTime != null) {
	            bindingResult.rejectValue(
	                    fieldPrefix + "blankTime",
	                    Constants.INPUT_INVALID,
	                    new String[] { "出勤時間・退勤時間" },
	                    null);
	        }
	    }

	    // 入力エラーがある場合、プルダウン用マップを再設定
	    if (bindingResult.hasErrors()) {
	        attendanceForm.setBlankTimes(attendanceUtil.setBlankTime());
	     // 濱邊樹 - Task.26
	     // 濱邊樹 - Task.27
	        // 時間プルダウンの設定
	        attendanceForm.setHourMap(attendanceUtil.getHourMap());
		 // 分プルダウンの設定
	        attendanceForm.setMinuteMap(attendanceUtil.getMinuteMap());
	    }
	}

	/**
	 * 勤怠登録・更新処理
	 * 
	 * @param attendanceForm
	 * @return 完了メッセージ
	 * @throws ParseException
	 */
	public String update(AttendanceForm attendanceForm) throws ParseException {

		Integer lmsUserId = loginUserUtil.isStudent() ? loginUserDto.getLmsUserId()
				: attendanceForm.getLmsUserId();

		// 入力された情報を更新用のエンティティに移し替え
		Date date = new Date();
		for (DailyAttendanceForm dailyAttendanceForm : attendanceForm.getAttendanceList()) {

			// 更新用エンティティ作成
			TStudentAttendance tStudentAttendance = new TStudentAttendance();
			// 日次勤怠フォームから更新用のエンティティにコピー
			BeanUtils.copyProperties(dailyAttendanceForm, tStudentAttendance);
			// 研修日付
			tStudentAttendance
					.setTrainingDate(dateUtil.parse(dailyAttendanceForm.getTrainingDate()));
			tStudentAttendance.setLmsUserId(lmsUserId);
			tStudentAttendance.setAccountId(loginUserDto.getAccountId());
		    // 濱邊樹 - Task.26
			// 濱邊樹 - Task.27
			// 出勤・退勤時刻
			String startTimeValue = dailyAttendanceForm.getTrainingStartTime();
			String endTimeValue = dailyAttendanceForm.getTrainingEndTime();

			// 出勤時刻整形
			if (startTimeValue == null || startTimeValue.isEmpty()) {
			    tStudentAttendance.setTrainingStartTime("");
			} else {
			    TrainingTime trainingStartTime = new TrainingTime(startTimeValue);
			    tStudentAttendance.setTrainingStartTime(trainingStartTime.getFormattedString());
			}

			// 退勤時刻整形
			if (endTimeValue == null || endTimeValue.isEmpty()) {
			    tStudentAttendance.setTrainingEndTime("");
			} else {
			    TrainingTime trainingEndTime = new TrainingTime(endTimeValue);
			    tStudentAttendance.setTrainingEndTime(trainingEndTime.getFormattedString());
			}

			// 中抜け時間
			tStudentAttendance.setBlankTime(dailyAttendanceForm.getBlankTime());

			// 遅刻早退ステータス
			if ((startTimeValue == null || startTimeValue.isEmpty())
			        && (endTimeValue == null || endTimeValue.isEmpty())) {

			    // 出勤・退勤時刻が両方未入力の場合は欠席
			    tStudentAttendance.setStatus((short) 1);

			} else if (startTimeValue != null && !startTimeValue.isEmpty()
			        && endTimeValue != null && !endTimeValue.isEmpty()) {

			    TrainingTime trainingStartTime = new TrainingTime(startTimeValue);
			    TrainingTime trainingEndTime = new TrainingTime(endTimeValue);

			    AttendanceStatusEnum attendanceStatusEnum =
			            attendanceUtil.getStatus(trainingStartTime, trainingEndTime);

			    tStudentAttendance.setStatus(attendanceStatusEnum.code);
			}
			// 備考
			tStudentAttendance.setNote(dailyAttendanceForm.getNote());
			// 更新者と更新日時
			tStudentAttendance.setLastModifiedUser(loginUserDto.getLmsUserId());
			tStudentAttendance.setLastModifiedDate(date);
			// 削除フラグ
			tStudentAttendance.setDeleteFlg(Constants.DB_FLG_FALSE);
			// 登録・更新判定
			if (dailyAttendanceForm.getStudentAttendanceId() == null) {

			    // 登録者と登録日時
			    tStudentAttendance.setFirstCreateUser(loginUserDto.getLmsUserId());
			    tStudentAttendance.setFirstCreateDate(date);

			    // 登録
			    tStudentAttendanceMapper.insert(tStudentAttendance);

			} else {

			    // 更新
			    tStudentAttendanceMapper.update(tStudentAttendance);
			}
		}
		// 完了メッセージ
		return messageUtil.getMessage(Constants.PROP_KEY_ATTENDANCE_UPDATE_NOTICE);
	}

}
