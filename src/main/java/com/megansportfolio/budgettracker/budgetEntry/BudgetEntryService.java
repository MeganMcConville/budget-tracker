package com.megansportfolio.budgettracker.budgetEntry;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.megansportfolio.budgettracker.budget.BudgetDao;
import com.megansportfolio.budgettracker.budget.BudgetService;
import com.megansportfolio.budgettracker.budget.Month;
import com.megansportfolio.budgettracker.budgetItem.BudgetItem;
import com.megansportfolio.budgettracker.budgetItem.BudgetItemDao;
import com.megansportfolio.budgettracker.budgetItem.BudgetItemType;
import com.megansportfolio.budgettracker.budgetItemUpdate.BudgetItemUpdate;
import com.megansportfolio.budgettracker.budgetItemUpdate.BudgetItemUpdateDao;
import com.megansportfolio.budgettracker.budgetItemUpdate.BudgetItemUpdateService;
import com.megansportfolio.budgettracker.sharedUser.SharedUserService;
import com.megansportfolio.budgettracker.user.User;
import com.megansportfolio.budgettracker.user.UserDao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Optional;

@Service
public class BudgetEntryService {

    Logger logger = LoggerFactory.getLogger(BudgetEntryService.class);
    private static final String SQS_QUEUE_URL = "https://sqs.us-west-1.amazonaws.com/998648443381/financefriend-budgetitems-local";

    @Autowired
    private BudgetEntryDao budgetEntryDao;

    @Autowired
    private BudgetItemDao budgetItemDao;

    @Autowired
    private BudgetItemUpdateDao budgetItemUpdateDao;

    @Autowired
    private UserDao userDao;

    @Autowired
    private SharedUserService sharedUserService;

    @Autowired
    private BudgetDao budgetDao;

    @Autowired
    private SqsClient sqsClient;

    @Autowired
    private ObjectMapper objectMapper;

    public void createBudgetEntry(String loggedInUserEmailAddress, BudgetEntry budgetEntry){
        BudgetItem budgetItem = budgetItemDao.getOne(budgetEntry.getBudgetItem().getId());
        User user = budgetItem.getBudget().getUser();
        User loggedInUser = userDao.findOneByUsernameIgnoreCase(loggedInUserEmailAddress);
        if(user.getId() != loggedInUser.getId() && !sharedUserService.isSharedUser(loggedInUserEmailAddress, budgetItem.getBudget().getId())){
            throw new RuntimeException();
        }
        Month month = Month.valueOfMonthNumber(budgetEntry.getMonthNumber());
        budgetEntry.setMonth(month);
        budgetEntryDao.save(budgetEntry);
    }

    @Scheduled(cron = "0 0 1 1 * ?")
    public void createRecurringMonthlyEntries(){
        Calendar cal = Calendar.getInstance();
        int month = (cal.get(Calendar.MONTH)) + 1;
        int year = (cal.get(Calendar.YEAR));

        List<BudgetItem> monthlyBudgetItems = budgetItemDao.findAllByBudgetItemType(BudgetItemType.MONTHLY);
        List<BudgetEntry> recurringMonthlyEntries = createRecurringEntries(monthlyBudgetItems, month, year);

        budgetEntryDao.saveAll(recurringMonthlyEntries);
    }

    @Scheduled(cron = "0 0 1 1 1 ?")
    public void createRecurringAnnualEntries(){
        Calendar cal = Calendar.getInstance();
        int month = (cal.get(Calendar.MONTH)) + 1;
        int year = (cal.get(Calendar.YEAR));


        List<BudgetItem> annualBudgetItems = budgetItemDao.findAllByBudgetItemType(BudgetItemType.ANNUAL);
        List<BudgetEntry> recurringAnnualEntries = createRecurringEntries(annualBudgetItems, month, year);

        budgetEntryDao.saveAll(recurringAnnualEntries);
    }

    @Scheduled(cron = "0 0 12 * * *")
    public void pollSQSForBudgetEntries(){
        try{
            ReceiveMessageRequest receiveMessageRequest = ReceiveMessageRequest.builder()
                    .maxNumberOfMessages(10)
                    .queueUrl(SQS_QUEUE_URL)
                    .build();
            ReceiveMessageResponse receiveMessageResponse = sqsClient.receiveMessage(receiveMessageRequest);
            if(!receiveMessageResponse.sdkHttpResponse().isSuccessful()){
                throw new RuntimeException("Tried to fetch SQS messages, AWS responded with status " +
                        receiveMessageResponse.sdkHttpResponse().statusCode());
            }
            List<Message> messages = receiveMessageResponse.messages();
            messages.forEach(x -> {
                try {
                    /**
                     * {
                     *   "amount": 10.00,
                     *   "notes": "video games",
                     *   "transientBudgetItemId": 1
                     *
                     * }
                     */
                    BudgetEntry budgetEntry = objectMapper.readValue(x.body(), BudgetEntry.class);
                    BudgetItem budgetItem = budgetItemDao.getOne(budgetEntry.getTransientBudgetItemId());
                    budgetEntry.setBudgetItem(budgetItem);
                    LocalDate now = LocalDate.now();
                    budgetEntry.setMonth(Month.valueOfMonthNumber(now.getMonthValue()));
                    budgetEntry.setYear(now.getYear());
                    budgetEntryDao.save(budgetEntry);
                    try{
                        DeleteMessageRequest deleteMessageRequest = DeleteMessageRequest.builder()
                                .receiptHandle(x.receiptHandle())
                                .queueUrl(SQS_QUEUE_URL)
                                .build();
                        DeleteMessageResponse deleteMessageResponse = sqsClient.deleteMessage(deleteMessageRequest);
                        if (!deleteMessageResponse.sdkHttpResponse().isSuccessful()){
                            throw new RuntimeException("Tried to fetch SQS messages, AWS responded with status " +
                                    deleteMessageResponse.sdkHttpResponse().statusCode());
                        }
                    }
                    catch(Exception e){
                        logger.error("Issue when deleting SQS message. Killing the app to prevent dupes", e);
                        System.exit(1);
                    }

                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });
        }
        catch (Exception e) {
            logger.error("Error when attempting to receive or handle SQS messages. Killing the app for visibility", e);
            System.exit(1);
        }

    }

    private List<BudgetEntry> createRecurringEntries(List<BudgetItem> budgetItemsOfType, int month, int year){

        List<BudgetEntry> createdRecurringEntries = new ArrayList<>();

        for(BudgetItem budgetItem : budgetItemsOfType){
            BudgetEntry budgetEntry = new BudgetEntry();
            budgetEntry.setNotes("Recurring charge");
            budgetEntry.setYear(year);
            if(budgetItem.getBudgetItemType() == BudgetItemType.MONTHLY){
                budgetEntry.setMonth(BudgetService.getDisplayMonth(month));
            }
            else{
                budgetEntry.setMonth(Month.JANUARY);
            }

            List<BudgetItemUpdate> budgetItemUpdates = budgetItemUpdateDao.findAllByBudgetItemId(budgetItem.getId());
            Optional<BudgetItemUpdate> correspondingUpdate = BudgetItemUpdateService.findCorrespondingBudgetItemUpdate(year, month, budgetItemUpdates);
            if(correspondingUpdate.isPresent()){
                if(correspondingUpdate.get().isRecurring()) {
                    budgetEntry.setAmount(correspondingUpdate.get().getAmount());
                    budgetEntry.setBudgetItem(budgetItem);
                    createdRecurringEntries.add(budgetEntry);
                }
            }
            else if(budgetItem.isRecurring()){
                budgetEntry.setBudgetItem(budgetItem);
                budgetEntry.setAmount(budgetItem.getAmount());
                createdRecurringEntries.add(budgetEntry);
            }
        }
        return createdRecurringEntries;
    }

}
